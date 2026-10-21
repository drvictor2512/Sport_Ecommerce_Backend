# Sport E-commerce Backend

REST API cửa hàng thể thao sử dụng **Java 21, Spring Boot, Spring Security/JWT và MongoDB Atlas**. Có catalog, coupon, giỏ hàng, đơn COD/VNPay Sandbox, đánh giá và quản trị.

## 1. Chuẩn bị

- Cài **JDK 21** và Git. Không cần cài Maven riêng: project có Maven Wrapper.
- Sau khi clone, mở terminal tại thư mục chứa `pom.xml`. Các lệnh dưới đây dùng **PowerShell trên Windows**.
- Đã được cấp quyền vào Atlas: xin chủ dự án connection string và cấu hình cần thiết qua kênh riêng.

Kiểm tra Java dùng để build **và** chạy đều là 21:

```powershell
java -version
.\mvnw.cmd -v
```

Nếu máy có cả JDK 17/21, đặt `JAVA_HOME` và `PATH` của terminal này về JDK 21; Project SDK trong IDE cũng chọn 21.

## 2. Cấu hình `.env`

Chỉ chạy lệnh này khi chưa có `.env` (không ghi đè cấu hình đang dùng):

```powershell
Copy-Item .env.example .env
```

Mở `.env` và cấu hình:

- `MONGODB_URI`: URI Atlas được cấp, **có tên database đúng với project**. Không giữ URI Mongo local trong file mẫu.
- `JWT_SECRET`: secret ngẫu nhiên tối thiểu 32 byte; không giữ giá trị `CHANGE_ME`. Giữ mặc định các thời hạn JWT nếu chưa cần thay đổi.
- `CLOUD_NAME`, `CLOUD_API_KEY`, `CLOUD_API_SECRET`: điền credential Cloudinary để upload ảnh.
- `RESEND_API_KEY`, `RESEND_DOMAIN`: điền cấu hình Resend hợp lệ để gửi OTP.
- `VNPAY_*`: có thể giữ cấu hình trống như file mẫu nếu chưa test thanh toán online; backend và COD vẫn chạy.
- Giữ các biến còn lại từ `.env.example`. Không commit `.env` hoặc chia sẻ mật khẩu/token công khai.

Mẫu URI (thay các phần `<...>` bằng thông tin được cấp):

```dotenv
MONGODB_URI=mongodb+srv://<DB_USER>:<DB_PASSWORD>@<CLUSTER_HOST>/<DB_NAME>?retryWrites=true&w=majority
```

Lưu ý: được mời vào project Atlas **không đồng nghĩa** đã có Database User hoặc IP được phép kết nối. Nếu chưa kết nối được, nhờ chủ dự án kiểm tra quyền Database User và thêm IP public hiện tại vào IP Access List. [Hướng dẫn MongoDB Atlas](https://www.mongodb.com/docs/atlas/connect-to-database-deployment/).

## 3. Build và kiểm tra database

```powershell
.\mvnw.cmd clean package -DskipTests

java '-Dloader.main=backend.tools.SchemaTool' -cp target/Nhom7_Backend-0.0.1-SNAPSHOT.jar org.springframework.boot.loader.launch.PropertiesLauncher audit
```

Lần build đầu cần Internet để tải Maven/dependency. `-DskipTests` bỏ qua chạy test; các test Java hiện được giữ local, không đi kèm bản clone.

Lệnh `audit` chỉ đọc database. **Chỉ khởi động khi kết quả có `ApiReady=true`.** Database dùng chung đã chuẩn bị sẵn thì không cần migration lại cho từng người.

Nếu `ApiReady=false`, gửi kết quả audit cho chủ dự án. **Không tự chạy `apply` trên Atlas dùng chung.** Khi cần cập nhật schema, chủ dự án phải kiểm tra đúng database, backup, dừng toàn bộ API/writer của nhóm; dùng cùng lệnh trên nhưng thay `audit` bằng `apply --confirm`, sau đó audit lại. Không tắt kiểm tra schema để né lỗi.

## 4. Khởi động và thử API

```powershell
java -jar target/Nhom7_Backend-0.0.1-SNAPSHOT.jar
```

Chạy từ thư mục gốc project để ứng dụng đọc được `.env`. Khi thấy `Started App`, mở:

- Swagger: [http://127.0.0.1:8080/swagger-ui/index.html](http://127.0.0.1:8080/swagger-ui/index.html)
- OpenAPI JSON: [http://127.0.0.1:8080/v3/api-docs](http://127.0.0.1:8080/v3/api-docs)
- API public để kiểm tra: `GET http://127.0.0.1:8080/api/products`.

Đăng nhập bằng `POST /api/auth/login` với JSON có `email` và `password` của tài khoản hợp lệ. Trên Swagger, lấy `data.token` rồi dán vào **Authorize** (chỉ token, không thêm `Bearer`). Trên Postman, dùng **Bearer Token** cho API cần đăng nhập; request login chọn **No Auth**.

Nếu không có tài khoản test, xin chủ dự án hoặc đăng ký/xác thực OTP sau khi cấu hình Resend. Không tự seed hay sửa dữ liệu của nhóm.

Sau mỗi lần pull thay đổi backend: build lại → audit schema → chạy lại API. Có thể chạy bằng IDE qua `backend.App`, với JDK 21 và working directory là thư mục gốc project.

## Lỗi thường gặp

- `UnsupportedClassVersionError` / class version `65.0`: đang chạy bằng Java 17; chuyển terminal sang JDK 21.
- MongoDB timeout hoặc authentication failed: kiểm tra URI, tên database, credential Database User, IP Access List và kết nối mạng.
- `Required unique index missing` / `Canonical keys/... are not ready`: schema chưa phù hợp; thực hiện bước audit và báo chủ dự án.
- JWT secret lỗi: thay `CHANGE_ME` bằng secret đủ dài.
- Port `8080` đang được dùng: dừng instance backend cũ hoặc chạy `java -jar target/Nhom7_Backend-0.0.1-SNAPSHOT.jar --server.port=8081` và đổi URL test tương ứng.

## Phạm vi backend đồ án

Backend không còn API audit event (`/api/admin/audit-events`), đối soát thanh toán
(`/api/admin/payments/{id}/reconcile`) và media cleanup (`/api/admin/media-cleanup`).
Không cần cấu hình `VNPAY_QUERY_IP` hoặc `MEDIA_CLEANUP_ENABLED`.

VNPay xác nhận thanh toán qua IPN đã kiểm tra chữ ký. Return URL và link hết hạn
không tự đánh dấu đã trả tiền hoặc hoàn kho/coupon. Trạng thái
`REQUIRES_RECONCILIATION` vẫn biểu thị kết quả IPN chưa xác định; backend không có
API đối soát tự động. Các trường hợp này cần kiểm tra thủ công tại VNPay.

Ảnh vẫn được upload và kiểm tra định dạng; ảnh cũ khi thay thế hoặc ảnh đã upload
trước một lỗi lưu dữ liệu sẽ được giữ trên Cloudinary, có thể xóa thủ công.
Metadata ngày tạo/sửa, xóa/khôi phục và kiểm duyệt gần nhất vẫn được giữ.
Lệnh `SchemaTool audit` kiểm tra schema database, độc lập với audit event đã gỡ.
Thay đổi mã nguồn này không xóa collection hoặc dữ liệu cũ trong database.

## AI chatbot tư vấn sản phẩm

Tích hợp Gemini Developer API qua Spring AI Google GenAI 2.0.1. Điền `GEMINI_API_KEY`
vào `.env` và khởi động lại backend. Có thể đổi `GEMINI_MODEL` (mặc định
`gemini-2.5-flash`) và `GEMINI_TIMEOUT_MS` (mặc định 20000 ms cho mỗi lần gọi).
Không cần cấu hình Vertex AI, embedding hoặc vector database. Key trống không
chặn startup; riêng API chatbot trả 503. Key sai, hết quota, timeout hoặc JSON AI
không hợp lệ trả 502, không lộ nội dung lỗi của nhà cung cấp.

Trên Postman, đăng nhập lấy JWT rồi gọi:

```http
POST http://localhost:8080/api/chatbot/messages
Authorization: Bearer <access_token>
Content-Type: application/json
```

```json
{
  "message": "Tôi cần giày chạy bộ Nike dưới 1 triệu đồng",
  "history": []
}
```

Response theo `ApiResponse`: `data.reply` là lời tư vấn, `data.products` chứa tối đa
5 sản phẩm với `id`, `name`, `brand`, `price`, `stockQuantity`, `imageUrls`, `reason`.
Frontend dùng các trường sản phẩm để hiển thị thẻ và dùng ID với API sản phẩm/giỏ
hiện tại. Render reply/reason dưới dạng text, không chèn HTML trực tiếp.

Để hỏi tiếp, frontend gửi các lượt gần nhất cùng câu hỏi mới:

```json
{
  "message": "Có mẫu nào rẻ hơn không?",
  "history": [
    {"role": "USER", "content": "Tôi cần giày chạy bộ Nike dưới 1 triệu đồng"},
    {"role": "ASSISTANT", "content": "<data.reply của câu trả lời trước>"}
  ]
}
```

Câu hỏi mới tối đa 1000 ký tự; history tối đa 8 lượt, mỗi lượt tối đa 4000 ký tự;
chỉ nhận role `USER` hoặc `ASSISTANT`. Chưa lưu lịch sử hội thoại vào MongoDB.
Câu hỏi, history và các trường catalog cần thiết được gửi đến Gemini; backend không
tự đính kèm JWT, thông tin tài khoản, đơn hàng hoặc giỏ hàng.

Mỗi request gọi AI tối đa hai lần: phân tích loại sản phẩm, thương hiệu, khoảng giá
VND và từ khóa; sau đó tư vấn từ tối đa 20 kết quả MongoDB, ưu tiên giá tăng dần.
Lọc `ACTIVE`, chưa xóa, tồn kho > 0 trực tiếp trong database; tên và mô tả dùng
regex literal, brand khớp chính xác không phân biệt hoa thường. Danh mục con được
chọn từ tối đa 300 lựa chọn thuộc 100 danh mục. Không tự nới bộ lọc khi không có
kết quả. Đây là tìm kiếm từ khóa kết hợp AI, chưa phải semantic/vector search toàn catalog.

Backend kiểm tra ID gợi ý thuộc kết quả truy vấn, rồi đọc lại các sản phẩm được chọn
để kiểm tra giá/tồn kho/trạng thái trước khi trả. Giá và tồn kho vẫn cần kiểm tra lại
khi checkout. Chatbot chỉ đọc dữ liệu, không thêm giỏ, đặt hàng hoặc thanh toán.
Giới hạn 4 request chatbot đồng thời trên mỗi instance; khi bận trả 503.

Thử các câu hỏi về môn thể thao, khoảng giá, thương hiệu và câu hỏi nối tiếp;
thử tiêu chí không có sản phẩm, thiếu JWT (401), message rỗng/history sai (400).
Bộ test tự động dùng model và MongoDB giả lập, không gọi Gemini thật hoặc database.
Tài liệu tích hợp: [Spring AI Google GenAI](https://docs.spring.io/spring-ai/reference/api/chat/google-genai-chat.html).
