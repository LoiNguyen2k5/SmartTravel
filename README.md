# SmartTravel — Hệ thống Website BookingTour Smart Travel

![Java 17](https://img.shields.io/badge/Java-17-ED8B00?style=flat&logo=openjdk&logoColor=white)
![Spring Boot 3.3.4](https://img.shields.io/badge/Spring%20Boot-3.3.4-6DB33F?style=flat&logo=springboot&logoColor=white)
![React 18](https://img.shields.io/badge/React-18.2-61DAFB?style=flat&logo=react&logoColor=black)
![TypeScript 5](https://img.shields.io/badge/TypeScript-5.2-3178C6?style=flat&logo=typescript&logoColor=white)
![Tailwind CSS 3.4](https://img.shields.io/badge/Tailwind%20CSS-3.4-06B6D4?style=flat&logo=tailwindcss&logoColor=white)
![MySQL 8.0 / TiDB Cloud](https://img.shields.io/badge/MySQL%208.0-TiDB%20Cloud-4479A1?style=flat&logo=mysql&logoColor=white)
![Gemini 2.5 Flash](https://img.shields.io/badge/Google%20Gemini-2.5%20Flash-4285F4?style=flat&logo=google&logoColor=white)

> **Đề tài Tiểu luận Chuyên ngành — Khoa Công nghệ Thông tin, Trường Đại học Công nghệ Kỹ thuật TP. Hồ Chí Minh (HCMUTE)**
>
> - **Tên đề tài:** Thiết kế và Xây dựng Hệ thống Website BookingTour Smart Travel
> - **Nhóm thực hiện (Nhóm 11):** Nguyễn Bảo Lợi (`23110256` — Nhóm trưởng) & Nguyễn Duy Quang (`23110290`)
> - **Giảng viên hướng dẫn:** ThS. Nguyễn Trần Thi Văn

---

## 1. Môi trường triển khai trực tuyến (Live Production)

| Thành phần | Hạ tầng | Đường dẫn truy cập công khai |
|---|---|---|
| **Frontend Web (SPA)** | Vercel Edge CDN | https://smart-travel-tan.vercel.app |
| **Backend REST API** | Render Cloud (Docker) | https://smarttravel-ls19.onrender.com/api/v1/tours |
| **OpenAPI / Swagger UI** | SpringDoc 2.5.0 | https://smarttravel-ls19.onrender.com/swagger-ui/index.html |
| **Cơ sở dữ liệu** | TiDB Cloud Starter (MySQL 8.0, TLS 4000) | Lược đồ `smart_travel_db` (22 bảng chuẩn 3NF, UTF8MB4) |

> **Lưu ý:** Backend triển khai trên gói Render Free có thể mất khoảng 30–45 giây khởi động nguội (*cold-start*) ở lần truy cập đầu tiên sau thời gian không có yêu cầu; các lượt truy cập kế tiếp phản hồi ở trạng thái hoạt động (*warm*). Đường dẫn gốc `/` được Spring Security bảo vệ nên cần truy cập qua `/swagger-ui/index.html` hoặc các endpoint `/api/v1/*`.

---

## 2. Chức năng chính theo 3 vai trò (RBAC)

- **Khách hàng (`ROLE_USER`):**
  - Đăng ký & xác thực tài khoản bằng mã OTP 6 chữ số qua Email (hiệu lực 60 giây), đăng nhập JWT Access Token (24 giờ), quên/đặt lại mật khẩu qua OTP.
  - Tìm kiếm & đặt tour nhanh liên hoàn tại Trang chủ, lọc tour 6 tiêu chí (điểm đi, điểm đến, phương tiện, thời lượng, loại tour, ngân sách + ngày khởi hành), xem thông tin chuyến bay đoàn & yêu cầu Visa.
  - Đặt tour với quy tắc **Cut-off 3 tầng** (3 ngày nội địa / 7 ngày quốc tế miễn Visa / `processingDays + bufferDays` theo mẫu Visa), phụ thu phòng đơn, áp dụng Voucher, khóa giữ chỗ tạm 3 phút (`PESSIMISTIC_WRITE`).
  - Thanh toán 100% hoặc đặt cọc 30% + tất toán 70% qua **VietQR (SePay Webhook + Polling 2s)**, **MoMo QR** hoặc **VNPay Sandbox / Thẻ quốc tế 3D-Secure** (`HMAC-SHA512`).
  - Nhận **E-Ticket mã QR** và **Hóa đơn điện tử VAT PDF** (kết xuất ở Backend bằng OpenPDF 2.0.3 + font Unicode `DejaVuSans.ttf`, gửi qua Brevo HTTPS API cổng 443), hủy đơn hoàn chỗ, ẩn mềm đơn đã hoàn tất/hủy.
  - Ủy quyền & tải bản mềm hồ sơ Visa vào Private Storage, theo dõi tiến độ xét duyệt theo thời gian thực.
  - Đánh giá 1–5 sao kèm ảnh thực tế (bắt buộc có đơn `COMPLETED`), gửi yêu cầu CSKH, trò chuyện với **Trợ lý ảo AI Chatbot** (`gemini-2.5-flash` + In-prompt RAG + Fallback NLP cục bộ).
- **Đại lý lữ hành (`ROLE_VENDOR`):**
  - Nộp hồ sơ pháp lý đăng ký đối tác (GPKD, CCCD) và quản lý hồ sơ ngân hàng đối soát tại `/vendor/profile` sau khi được duyệt.
  - Quản lý tour (mặc định `PENDING_APPROVAL` chờ Admin kiểm duyệt), dùng **AI tạo mô tả chuẩn SEO & lịch trình JSON**, quản lý lịch khởi hành (`TourSchedule`), thư viện Mẫu Visa quốc gia.
  - Quản lý đơn đặt tour, quét mã QR **Check-in (`CHECKED_IN`)**, chốt hoàn thành đợt (`COMPLETED`), hủy đơn có lý do, xử lý hoàn tiền (`REFUNDED`, mức 100%/50%/0%).
  - Sơ duyệt bản mềm hồ sơ Visa (stream tệp bảo mật `Cache-Control: private, no-store`), cập nhật mã biên nhận ĐSQ kèm nhật ký truy vết `visa_status_logs`.
  - Theo dõi Dashboard doanh thu (xuất CSV) và chạy **AI Phân tích cảm xúc đánh giá** khách hàng.
- **Quản trị viên (`ROLE_ADMIN` — 9 màn hình quản trị):**
  - Dashboard toàn sàn (GMV, hoa hồng sàn `10%` + phí cổng `1,5%`, thực nhận đại lý `88,5%`, Top 5 địa danh, 6 đơn gần nhất) & AI phân tích cảm xúc.
  - Lọc và khóa/mở khóa tài khoản Blacklist (bảo vệ Admin gốc, tách biệt cờ `enabled` và `email_verified`).
  - Phê duyệt/từ chối/thu hồi hồ sơ đối tác Vendor, kiểm duyệt tour (`APPROVED`/`REJECTED` kèm lý do), quản trị Địa danh & Voucher.
  - Quản lý giao dịch, đối soát & chốt quyết toán doanh thu Vendor (`POST /api/v1/admin/settlements/{vendorId}/settle`), tiếp nhận & phản hồi CSKH qua Email (`/admin/contacts`).

---

## 3. Công nghệ & Kiến trúc hệ thống

| Tầng | Công nghệ áp dụng thực tế |
|---|---|
| **Backend** | Java 17 LTS, Spring Boot 3.3.4, Spring Data JPA (Hibernate), Spring Security 6, JJWT 0.12.5, OpenPDF 2.0.3, SpringDoc OpenAPI 2.5.0, Lombok (`18` REST Controllers / `110` phương thức API) |
| **Frontend** | React 18.2, TypeScript 5.2 (`strict: true`), Vite 5.1, Tailwind CSS 3.4, React Router DOM 6, Axios, Lucide React, Responsive 280px–4K *(TanStack React Query 5, Leaflet và jsPDF đã cài sẵn trong `package.json` cho hướng mở rộng)* |
| **Cơ sở dữ liệu** | MySQL 8.0 / TiDB Cloud Starter — `22` bảng chuẩn 3NF (`21` `@Entity` + `user_roles`, `266` cột, `BigDecimal` tiền tệ) |
| **Tác vụ ngầm (3 Jobs)** | `BookingCleanupScheduler` (20s thu hồi đơn `PENDING` quá 3 phút), `VisaDocumentCleanupScheduler` (03:00 tự xóa tệp Visa sau 30 ngày), `TourScheduleLifecycleService` (00:05 tự chốt đợt quá hạn `endDate`) |
| **Dịch vụ ngoài** | Google Gemini API (`gemini-2.5-flash`), VNPay Sandbox, SePay VietQR, Brevo HTTPS API (cổng 443) / Gmail SMTP (local), Cloudinary CDN |
| **Chất lượng & CI/CD** | GitHub Actions 6 chặng, JUnit 5 + Mockito (`47/47` PASS), JaCoCo 0.8.13 (`62,00%` toàn Backend / `71,35%` `services.impl`), `tsc`, ESLint, Checkstyle, PMD, SpotBugs, Gitleaks (`0` leaks trên HEAD) |

---

## 4. Cấu trúc kho mã nguồn

```text
SmartTravel/
├── backend/                     # Spring Boot 3.3.4 REST API (181 main + 11 test Java files)
│   ├── src/main/java/com/smarttravel/
│   │   ├── config/              # SecurityConfig, CorsConfig, OpenApiConfig, DataInitializer
│   │   ├── controllers/         # 18 REST Controllers (/api/v1/*)
│   │   ├── dto/                 # Request / Response DTOs + ApiResponse<T>
│   │   ├── entities/            # 21 JPA Entities (22 bảng MySQL 3NF)
│   │   ├── enums/               # 13 Enums (BookingStatus, TourStatus, VisaApplicationStatus...)
│   │   ├── exceptions/          # GlobalExceptionHandler + Domain Exceptions
│   │   ├── repositories/        # 20 Spring Data JPA Repositories (@EntityGraph, PESSIMISTIC_WRITE)
│   │   ├── security/            # JwtProvider, JwtAuthTokenFilter, UserPrincipal
│   │   ├── services/            # Interfaces, 20 *ServiceImpl & 3 Scheduled Jobs
│   │   └── utils/               # BookingFinancialUtils, VietnameseNumberToWords...
│   ├── src/test/java/           # 11 lớp Unit Test (47/47 PASS)
│   ├── Dockerfile               # Multi-stage Build (Maven + eclipse-temurin:17-jre-alpine)
│   ├── checkstyle.xml           # Cấu hình Checkstyle 10.21
│   ├── ci-settings.xml          # Google Maven Central Mirror cho CI/Docker
│   └── pom.xml
├── frontend/                    # React 18 + TypeScript 5 + Vite 5 SPA (127 TS/TSX + 3 JS)
│   ├── src/
│   │   ├── components/          # Components chia theo miền (admin, booking, chat, payment, tour, vendor, visa...)
│   │   ├── context/             # AuthContext
│   │   ├── hooks/               # Custom Hooks (useAuth, useDebounce, useRefetchOnFocus...)
│   │   ├── layouts/             # MainLayout, VendorLayout, AdminLayout
│   │   ├── pages/               # 34 trang hoạt động (auth, customer, vendor, admin)
│   │   ├── routes/              # AppRoutes (ProtectedRoute, RoleBasedRoute)
│   │   ├── services/            # 18 API service modules bọc quanh axiosClient.ts
│   │   ├── types/               # TypeScript DTO interfaces
│   │   └── utils/               # Formatters, validators, transport metadata
│   ├── eslint.config.js
│   ├── tsconfig.json
│   └── vercel.json
├── .github/workflows/ci-cd.yml  # Pipeline CI/CD 6 chặng GitHub Actions
├── .editorconfig                # Quy ước định dạng chung
└── CODING_CONVENTION.md         # Tài liệu quy ước mã nguồn toàn dự án
```

---

## 5. Hướng dẫn cài đặt và chạy cục bộ (Local Development)

### Yêu cầu môi trường
- **JDK 17+**, **Maven 3.9+**
- **Node.js 20+** & **npm**
- **MySQL 8.0+** (cổng mặc định `3306`, tự động tạo lược đồ `smart_travel_db`)

### Bước 1: Clone kho mã nguồn
```bash
git clone https://github.com/LoiNguyen2k5/SmartTravel.git
cd SmartTravel
```

### Bước 2: Cấu hình biến môi trường Backend
Tạo tệp `backend/src/main/resources/application-local.yml` *(đã nằm trong `.gitignore`, tuyệt đối không commit)* hoặc khai báo biến môi trường hệ thống:

```yaml
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/smart_travel_db?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true&createDatabaseIfNotExist=true
    username: root
    password: <YOUR_MYSQL_PASSWORD>
  mail:
    username: <YOUR_GMAIL_ADDRESS>
    password: <YOUR_GMAIL_APP_PASSWORD>

app:
  jwt:
    # Bắt buộc tối thiểu 32 ký tự (256-bit cho HS256)
    secret: <YOUR_JWT_SECRET_MIN_32_CHARS>
  brevo:
    api-key: <YOUR_BREVO_API_KEY>          # Dùng cho Production (HTTPS 443)
    sender-email: <YOUR_SENDER_EMAIL>
  cloudinary:
    cloud-name: <YOUR_CLOUDINARY_NAME>
    api-key: <YOUR_CLOUDINARY_KEY>
    api-secret: <YOUR_CLOUDINARY_SECRET>
  sepay:
    api-token: <YOUR_SEPAY_API_TOKEN>
    webhook-secret: <YOUR_SEPAY_WEBHOOK_SECRET>

gemini:
  api-key: <YOUR_GEMINI_API_KEY>
```

### Bước 3: Khởi chạy Backend (Spring Boot)
```bash
cd backend
mvn spring-boot:run
```
- API chạy tại `http://localhost:8080/api/v1`
- Swagger UI tại `http://localhost:8080/swagger-ui.html`
- Dữ liệu mẫu (`roles`, tài khoản mẫu, địa danh, tour, lịch khởi hành, voucher) được tự động nạp khi khởi chạy qua `DataInitializer` (hoặc nhập từ `backend/src/main/resources/seed_data.sql`).

### Bước 4: Khởi chạy Frontend (React + Vite)
```bash
cd frontend
npm install
npm run dev
```
- Giao diện chạy tại `http://localhost:5173` (mặc định trỏ API về `http://localhost:8080/api/v1`; có thể đổi qua biến `VITE_API_BASE_URL` trong `frontend/.env.local`).

### Chạy Backend bằng Docker (tùy chọn)
```bash
docker build -t smarttravel-backend ./backend
docker run -p 8080:8080 -e JWT_SECRET=<YOUR_JWT_SECRET_MIN_32_CHARS> smarttravel-backend
```

---

## 6. Kiểm thử, Phân tích tĩnh & Quy ước mã nguồn

Chi tiết quy chuẩn lập trình xem tại [`CODING_CONVENTION.md`](./CODING_CONVENTION.md).

```bash
# 1. Kiểm tra kiểu & lint Frontend
cd frontend
npx tsc --noEmit
npm run lint
npm run build

# 2. Chạy toàn bộ 47 Unit Test, xuất báo cáo JaCoCo và phân tích tĩnh Backend
cd ../backend
mvn -B test checkstyle:check pmd:check spotbugs:spotbugs
# Báo cáo độ phủ JaCoCo tại: backend/target/site/jacoco/index.html

# 3. Quét bí mật (Secret Scanning) toàn bộ lịch sử Git
cd ..
gitleaks git --redact --verbose
```

---

## 7. Pipeline CI/CD (GitHub Actions)

Mỗi lượt `push` / `pull_request` lên nhánh `main` tự động chạy 6 chặng trong [`.github/workflows/ci-cd.yml`](./.github/workflows/ci-cd.yml):
1. **Code Check & Typecheck:** `npx tsc --noEmit` (Frontend) & `mvn validate` với Google Maven Mirror (Backend).
2. **Backend Test & Package:** `mvn clean package`, chạy `47/47` Unit Test và xuất artifact báo cáo Surefire + JaCoCo.
3. **Frontend Build:** `npm run build` kiểm chứng gói đóng gói Vite Production.
4. **Security & Secret Scan:** Chặn rò rỉ tệp `.env`/khóa bí mật và chạy `npm audit --omit=dev`.
5. **Docker Build Verify:** Kiểm chứng đóng gói multi-stage `backend/Dockerfile`.
6. **Production Health Check:** Kiểm tra HTTP 200 tự động trên Vercel và Render Cloud.
