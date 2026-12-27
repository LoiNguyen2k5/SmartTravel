# TÀI LIỆU QUY ƯỚC MÃ NGUỒN (CODING CONVENTION) — DỰ ÁN SMARTTRAVEL

- **Đề tài:** Thiết kế và xây dựng hệ thống website BookingTour Smart Travel
- **Nhóm thực hiện:** Nguyễn Bảo Lợi (MSSV: 23110256 — Nhóm trưởng), Nguyễn Duy Quang (MSSV: 23110290)
- **Giảng viên hướng dẫn:** ThS. Nguyễn Trần Thi Văn
- **Kho mã nguồn:** `https://github.com/LoiNguyen2k5/SmartTravel`
- **Phạm vi áp dụng:** Toàn bộ mã nguồn Backend (`backend/` — Java 17, Spring Boot 3.3.4), Frontend (`frontend/` — TypeScript 5, React 18, Tailwind CSS 3), Cơ sở dữ liệu (MySQL 8.0), cấu hình CI/CD và quy trình Git.

---

## 1. Mục tiêu và Cơ chế Áp dụng Thực tế

Tài liệu này tổng hợp các quy tắc viết mã mà hai thành viên nhóm SmartTravel thống nhất áp dụng xuyên suốt dự án. Mọi quy tắc đều gắn liền với **tệp cấu hình thực thi tự động** trong kho mã nguồn, không dừng ở quy ước giấy:

| Phạm vi | Tệp cấu hình thực thi trong repo | Công cụ kiểm tra |
|---|---|---|
| Định dạng chung (UTF-8, thụt lề, khoảng trắng cuối dòng) | [`.editorconfig`](./.editorconfig) | IDE (VS Code / IntelliJ) |
| Frontend TypeScript strictness | [`frontend/tsconfig.json`](./frontend/tsconfig.json) | `npx tsc --noEmit` (chạy trên CI Chặng 1) |
| Frontend Lint (React 18 + TypeScript 5) | [`frontend/eslint.config.js`](./frontend/eslint.config.js) | `npm --prefix frontend run lint` |
| Backend Style & Coding Rules (Java 17) | [`backend/checkstyle.xml`](./backend/checkstyle.xml), [`backend/pom.xml`](./backend/pom.xml) | `mvn -f backend/pom.xml checkstyle:check` |
| Backend Code Smells & Static Bugs | [`backend/pom.xml`](./backend/pom.xml) | `mvn -f backend/pom.xml pmd:check spotbugs:spotbugs` |
| Quét lộ thông tin bí mật (Secret Scanning) | [`.gitignore`](./.gitignore), [`.github/workflows/ci-cd.yml`](./.github/workflows/ci-cd.yml) | `gitleaks git --redact` & CI Chặng 4 |
| Quy trình kiểm thử tự động & CI/CD | [`.github/workflows/ci-cd.yml`](./.github/workflows/ci-cd.yml) | GitHub Actions 6 chặng |

---

## 2. Quy ước chung cho toàn dự án

1. **Bộ mã ký tự và thụt lề (`.editorconfig`):**
   - Toàn bộ tệp mã nguồn dùng bảng mã **UTF-8**, thụt lề bằng dấu cách (**Space**, không dùng Tab).
   - **Java / XML:** thụt lề **4 spaces** (`indent_size = 4`).
   - **TypeScript / TSX / JS / JSON / YAML / CSS / HTML:** thụt lề **2 spaces** (`indent_size = 2`).
   - Xóa khoảng trắng thừa cuối dòng (`trim_trailing_whitespace = true`) và kết thúc tệp bằng ký tự xuống dòng (`insert_final_newline = true`).
2. **Ngôn ngữ đặt tên và tài liệu:**
   - Tên lớp, biến, hàm, phương thức, cột CSDL, URL API viết bằng **tiếng Anh** chuẩn xác, có nghĩa (ví dụ: `TourSchedule`, `remainingSeats`, `calculateDepositAmount`).
   - Thông báo lỗi trả về người dùng cuối (`message` trong `ApiResponse` / `ErrorResponse`), mô tả Swagger `@Operation(summary = ...)` và nhận xét nghiệp vụ phức tạp viết bằng **tiếng Việt có dấu** nhất quán.
3. **Bình luận (Comment):**
   - Chỉ viết comment giải thích **lý do / quy tắc nghiệp vụ** (ví dụ: quy tắc khóa cổng đặt tour 3 tầng, lý do dùng Brevo HTTPS cổng 443 vì Render Free chặn SMTP 587). Không viết comment mô tả lại cú pháp hiển nhiên.

---

## 3. Quy ước Backend (Java 17 / Spring Boot 3.3.4)

### 3.1. Kiến trúc phân tầng và tổ chức gói (`com.smarttravel`)

Mã nguồn Backend (181 tệp chính + 11 tệp kiểm thử với 47/47 Unit Test PASS; độ phủ JaCoCo 62,00% toàn Backend và 71,35% tầng `services.impl`) tuân thủ nghiêm ngặt kiến trúc phân tầng (**Layered Architecture**), không gọi vượt tầng:

| Gói (Package) | Vai trò và quy tắc bắt buộc | Ví dụ thực tế trong dự án |
|---|---|---|
| `controllers` | Tiếp nhận HTTP Request, xác thực đầu vào (`@Valid`), phân quyền (`@PreAuthorize`), ủy quyền cho `Service`. **Không viết logic nghiệp vụ hoặc gọi thẳng `Repository`.** | `TourController`, `BookingController`, `VisaController` (18 controllers) |
| `services` / `services.impl` | Tách rõ Interface (`*Service`) và lớp triển khai (`*ServiceImpl`); quản lý giao dịch (`@Transactional`). | `TourService` → `TourServiceImpl`, `BookingService` → `BookingServiceImpl` |
| `repositories` | Kế thừa `JpaRepository<Entity, Long>`, dùng `@EntityGraph` / JPQL để tránh lỗi truy vấn N+1. | `TourRepository`, `BookingRepository` |
| `entities` | Ánh xạ bảng MySQL (`@Entity`, `@Table`); 19/21 entity kế thừa `BaseEntity` (`id`, `createdAt`, `updatedAt`). Không trả Entity trực tiếp ra API. | `BaseEntity`, `Tour`, `TourSchedule`, `VisaApplication` |
| `dto.request` / `dto.response` | Tách biệt dữ liệu vào/ra API; áp dụng Jakarta Validation (`@NotBlank`, `@NotNull`, `@Min`, `@Email`) trên Request DTO. | `TourCreateRequest`, `TourResponse`, `ApiResponse<T>` |
| `enums` | Khai báo các tập trạng thái hữu hạn bằng `UPPER_SNAKE_CASE`. | `TourStatus`, `BookingStatus`, `VisaApplicationStatus`, `RoleEnum` |
| `exceptions` | Ngoại lệ nghiệp vụ kế thừa `RuntimeException`, xử lý tập trung tại `GlobalExceptionHandler`. | `BadRequestException`, `ResourceNotFoundException`, `ForbiddenException` |
| `security` | Xác thực JWT stateless (`JwtProvider`, `JwtAuthTokenFilter`), `UserPrincipal`, handler 401/403. | `JwtProvider`, `CustomAuthenticationEntryPoint` |
| `config` / `utils` | Cấu hình Spring Security, CORS, OpenAPI, Auditing và hàm tiện ích thuần túy. | `SecurityConfig`, `CorsConfig` |

### 3.2. Quy tắc đặt tên Java

| Đối tượng | Quy tắc | Ví dụ đúng | Ví dụ tránh |
|---|---|---|---|
| Package | Chữ thường hoàn toàn (`lowercase`) | `com.smarttravel.services.impl` | `com.smartTravel.Services` |
| Class / Interface / Enum | `PascalCase` (danh từ) | `TourScheduleController`, `VisaServiceImpl` | `tourController`, `visa_service` |
| Method / Biến cục bộ / Field | `camelCase` (động từ cho hàm) | `getAllActiveTours()`, `remainingSeats` | `GetTours()`, `remaining_seats` |
| Hằng số (`static final`) | `UPPER_SNAKE_CASE` | `MAX_HOLD_MINUTES`, `COMMISSION_RATE` | `maxHoldMinutes` |
| Tên tệp | Trùng khớp 100% tên lớp `public` (`OuterTypeFilename`) | `BookingServiceImpl.java` | `bookingservice.java` |

### 3.3. Quy tắc tiêm phụ thuộc, Giao dịch, Tiền tệ và Logging

1. **Constructor Injection bắt buộc:** Sử dụng `@RequiredArgsConstructor` (Lombok) kết hợp `private final` cho tất cả dependency. **Không sử dụng `@Autowired` trực tiếp trên field.**
2. **Quản lý giao dịch (`@Transactional`):**
   - Các phương thức chỉ đọc trong `*ServiceImpl` gắn `@Transactional(readOnly = true)` (ví dụ: `TourServiceImpl.getAllActiveTours()`).
   - Các phương thức thay đổi dữ liệu / trừ chỗ đặt tour / cập nhật trạng thái thanh toán bắt buộc gắn `@Transactional`.
3. **Kiểu dữ liệu tiền tệ:** 100% trường liên quan đến giá tiền, đặt cọc, giảm giá, hoa hồng sử dụng **`java.math.BigDecimal`** (tương ứng `DECIMAL(12,2)` trong MySQL). Cấm dùng `float`/`double` để tránh sai số làm tròn.
4. **Ghi log:** Dùng `@Slf4j` của Lombok (`log.info`, `log.warn`, `log.error` với placeholder `{}`). Không dùng `System.out.println` trong mã nghiệp vụ và không ghi mật khẩu/token/OTP ra log.
5. **Độ dài dòng & Imports (`backend/checkstyle.xml`):**
   - Độ dài dòng tối đa **140 ký tự** (trừ `package`, `import` và URL).
   - Luôn có dấu ngoặc nhọn `{}` cho khối `if`, `else`, `for`, `while` (`NeedBraces`).
   - Hạn chế wildcard import (`import java.util.*;`), không để lại import thừa (`UnusedImports`, `RedundantImport`) hoặc khối `catch` rỗng (`EmptyCatchBlock`).

### 3.4. Quy ước hợp đồng REST API và xử lý ngoại lệ

- **Đường dẫn API:** Tiền tố `/api/v1/<tài-nguyên-số-nhiều-kebab-case>` (ví dụ: `/api/v1/tours`, `/api/v1/vendor-applications`, `/api/v1/tour-schedules`).
- **Khuôn mẫu phản hồi thành công:** 100% endpoint trả về `ResponseEntity<ApiResponse<T>>` gồm 5 trường (`status`, `success`, `message`, `data`, `timestamp`) thông qua factory `ApiResponse.success(...)` hoặc `ApiResponse.created(...)`.
- **Xử lý lỗi tập trung:** Ném ngoại lệ miền nghiệp vụ (`ResourceNotFoundException` → 404, `BadRequestException` → 400, `UnauthorizedException` → 401, `ForbiddenException` → 403); `GlobalExceptionHandler` (`@RestControllerAdvice`) chuẩn hóa thành `ErrorResponse` kèm danh sách `ValidationErrorDetail` khi `@Valid` thất bại.
- **Tài liệu OpenAPI:** Mọi Controller gắn `@Tag(...)`, mọi endpoint gắn `@Operation(summary = ...)`.

---

## 4. Quy ước Frontend (TypeScript 5 / React 18 / Tailwind CSS 3)

### 4.1. Cấu trúc thư mục (`frontend/src/`)

| Thư mục | Mục đích & Quy tắc đặt tên tệp | Ví dụ thực tế |
|---|---|---|
| `components/<domain>/` | Thành phần UI tái sử dụng chia theo miền (`admin`, `booking`, `chat`, `common`, `home`, `itinerary`, `map`, `payment`, `tour`, `vendor`, `visa`). Tên tệp `PascalCase.tsx`. | `AiChatWidget.tsx`, `TourCard.tsx` |
| `pages/<role>/` | Trang định tuyến theo vai trò (`auth`, `customer`, `vendor`, `admin`), kết thúc bằng hậu tố `Page.tsx`. | `HomePage.tsx`, `CheckoutPage.tsx`, `VendorApprovalPage.tsx` |
| `layouts/` | Khung bố cục dùng chung, kết thúc bằng `Layout.tsx`. | `MainLayout.tsx`, `AdminLayout.tsx` |
| `services/` | Lớp gọi API bọc quanh `axiosClient.ts`, đặt tên `<domain>Service.ts` (`camelCase`). Không gọi `fetch`/`axios` rải rác trong component. | `tourService.ts`, `bookingService.ts`, `visaService.ts` |
| `types/` | Khai báo `interface` / `type` ánh xạ DTO từ Backend, đặt tên `camelCase.ts`. | `common.ts` (`ApiResponse<T>`), `tour.ts`, `visa.ts` |
| `hooks/` | Custom React Hooks, bắt buộc bắt đầu bằng tiền tố `use` (`camelCase.ts`). | `useAuth.ts`, `useDebounce.ts`, `useFetch.ts` |
| `context/` | Trạng thái toàn cục React Context (`PascalCaseContext.tsx`). | `AuthContext.tsx` |
| `utils/` | Hàm thuần định dạng, kiểm tra hợp lệ, hằng số (`camelCase.ts`). | `formatters.ts`, `validators.ts`, `tourTransport.ts` |

### 4.2. Quy tắc TypeScript & React (cưỡng chế qua `tsconfig.json` và `eslint.config.js`)

1. **Strict TypeScript (`frontend/tsconfig.json`):**
   - Bật `strict: true`, `noUnusedLocals: true`, `noUnusedParameters: true`, `noFallthroughCasesInSwitch: true`.
   - Ưu tiên khai báo `interface` tường minh cho props và dữ liệu API; hạn chế tối đa kiểu `any` (cảnh báo bởi `@typescript-eslint/no-explicit-any`).
   - Mọi kiểu phản hồi API dùng generic `ApiResponse<T>` trong `src/types/common.ts`.
2. **React Hooks & Functional Components:**
   - 100% component viết bằng **Function Component** + Hooks (không dùng Class Component).
   - Tuân thủ tuyệt đối `react-hooks/rules-of-hooks` (`error`) và khai báo đủ dependency cho `useEffect`/`useCallback`/`useMemo` (`react-hooks/exhaustive-deps`).
3. **Quản lý gọi API & Biến môi trường:**
   - Tất cả request đi qua `axiosClient.ts` (timeout 60.000ms chịu cold-start Render, tự đính kèm header `Authorization: Bearer <token>`, xử lý tập trung 401/403/500).
   - Biến môi trường phía client bắt buộc có tiền tố `VITE_` (`import.meta.env.VITE_API_BASE_URL`), tuyệt đối không chứa bí mật phía server.
4. **Định dạng & Log:**
   - Dùng dấu nháy đơn `'...'`, thụt lề 2 spaces, kết thúc câu lệnh bằng dấu `;`.
   - Không để lại `console.log` debug khi merge vào `main` (`no-console` chỉ cho phép `console.warn` và `console.error`).
   - Không để khối `catch` rỗng hoàn toàn (`no-empty`); biến bỏ qua có chủ đích đặt tiền tố `_`.

---

## 5. Quy ước Cơ sở dữ liệu (MySQL 8.0)

- **Tên bảng:** `snake_case`, số nhiều (`users`, `tours`, `tour_schedules`, `vendor_applications`, `visa_applications`, `visa_status_logs`).
- **Tên cột:** `snake_case` (`departure_date`, `remaining_seats`, `created_at`, `updated_at`), khớp trực tiếp qua `@Column(name = "...")`.
- **Khóa chính & Thời gian:** `BIGINT AUTO_INCREMENT` (`id`), mọi bảng nghiệp vụ chính có `created_at` và `updated_at`.
- **Tiền tệ & Toàn vẹn:** Mọi cột tiền tệ kiểu `DECIMAL(12,2)`; mọi thay đổi trạng thái hồ sơ Visa ghi nhận vết kiểm toán vào `visa_status_logs`.

---

## 6. Quy ước Bảo mật và Quản lý Secret

1. **Tách biệt cấu hình nhạy cảm:**
   - Tuyệt đối **không commit** mật khẩu CSDL production, khóa ký JWT (`JWT_SECRET`), khóa API (`GEMINI_API_KEY`, `BREVO_API_KEY`, `SEPAY_API_TOKEN`, `CLOUDINARY_API_SECRET`, `SPRING_MAIL_PASSWORD`), hoặc tệp `.env`, `.env.local`, `application-local.yml`, `*.pem`, `*.key`, `*.p12`.
   - Mọi bí mật đọc qua biến môi trường Spring `${ENV_VAR:}` (kể cả `app.jwt.secret: ${JWT_SECRET:}` kèm kiểm tra độ dài tối thiểu 32 byte tại `JwtProvider`) hoặc cấu hình cục bộ nằm trong `.gitignore`.
2. **Xử lý tệp nhạy cảm của người dùng (Hồ sơ Visa):**
   - Lưu trữ tại vùng Private Storage (`uploads/visa-documents/app-{id}/`), không công khai qua static URL; trả tệp qua API có xác thực quyền sở hữu + header `Cache-Control: private, no-store`; tự động xóa sau 30 ngày (`VisaDocumentCleanupScheduler`).
3. **Kiểm tra tự động trước khi đẩy mã:**
   - Chạy `gitleaks git --redact` cục bộ khi thêm cấu hình mới và dựa vào Chặng 4 (`Security & Secret Scan`) trên GitHub Actions để chặn tệp `.env`/khóa API lọt vào nhánh `main`.
   - Khi phát hiện khóa từng lọt vào lịch sử Git: thu hồi (revoke/rotate) khóa ngay lập tức tại nhà cung cấp trước khi dọn lịch sử.

---

## 7. Quy ước Git, Nhánh và Review Mã nguồn

### 7.1. Quy tắc thông điệp Commit (Conventional Commits)

Định dạng bắt buộc: `<type>(<scope>): <mô tả ngắn gọn>` (scope tùy chọn).

| Type | Ý nghĩa | Ví dụ thực tế trong lịch sử dự án |
|---|---|---|
| `feat` | Thêm tính năng mới | `feat(ui): cascading quick tour search on home and show departure date on vendor bookings` |
| `fix` | Sửa lỗi | `fix(ai): normalize chat history, add transient retry, and upgrade DB-backed fallback` |
| `style` | Chỉnh sửa giao diện, định dạng, màu sắc (không đổi logic) | `style(visa): sync light Warm Ocean theme across customer and vendor visa UI` |
| `refactor` | Tái cấu trúc mã nguồn | `refactor(booking): extract cut-off calculation helper` |
| `test` | Thêm hoặc cập nhật bài kiểm thử | `test(coverage): enable JaCoCo 0.8.13 coverage reporting and add core business service unit tests` |
| `ci` | Thay đổi pipeline CI/CD | `ci(maven): use Google Maven Central mirror and maven cache to avoid 429 rate limits` |
| `chore` | Tác vụ bảo trì, cấu hình, bảo mật | `chore(security): move mail and SePay secret fallbacks out of application.yml` |
| `perf` | Tối ưu hiệu năng | `perf(tours): eliminate N+1 query with EntityGraph` |
| `merge` | Tích hợp nhánh tính năng/sửa lỗi vào `main` | `merge: integrate LOI-01..07 fixes from fix/booking-visa-ledger-pdf-email` |

> **Minh chứng áp dụng thực tế:** Thống kê toàn bộ **95 commit** trên nhánh `main` (đến commit `77a684e` ngày 26/12/2026) cho thấy **89/95 commit (93,7%)** tuân thủ quy ước tiền tố (`fix`: 34, `feat`: 32, `chore`: 6, `merge`: 6, `style`: 5, `test`: 3, `ci`: 2, `perf`: 1; nếu không tính 6 commit tiền tố `merge:` theo chuẩn Conventional Commits nghiêm ngặt là **83/95 commit — 87,4%**; 6 commit còn lại là các commit khởi tạo đầu kỳ và merge tự động của Git).

### 7.2. Quy ước đặt tên nhánh và Quy trình Merge

- Nhánh chính triển khai tự động (Production): `main`.
- Nhánh phát triển tính năng: `feat/<tên-ngắn>` hoặc `feature/<tên-ngắn>` (ví dụ: `feat/deposit-vat-invoice`, `feature/thu-tuc-visa`, `feature/payment-qr-refactor`).
- Nhánh sửa lỗi: `fix/<tên-lỗi>` (ví dụ: `fix/booking-visa-ledger-pdf-email`, `fix/pdf-invoice-and-tour-approval`, `fix/vendor-visa-ui-colors`).
- Mọi Pull Request / Push lên `main` phải vượt qua Pipeline CI/CD 6 chặng (`.github/workflows/ci-cd.yml`): *Code Check & Typecheck → Backend Test & Package (JUnit 5 + JaCoCo) → Frontend Build → Security & Secret Scan → Docker Build Verify → Production Health Check*.

---

## 8. Checklist Kiểm tra Chất lượng Trước Khi Nộp / Merge

```powershell
# 1. Kiểm tra Frontend (TypeScript + ESLint)
cd frontend
npx tsc --noEmit
npm run lint

# 2. Kiểm tra Backend (Unit Test + Checkstyle + PMD + SpotBugs)
cd ..\backend
mvn -B test checkstyle:check pmd:check spotbugs:spotbugs

# 3. Quét Secret toàn bộ lịch sử Git
cd ..
gitleaks git --redact --verbose
```
