package backend.configure;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.responses.ApiResponse;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.ArrayList;
import java.util.LinkedHashMap;

@Configuration
public class SwaggerConfig {

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("WWWJAVA Sports Store API")
                        .version("1.0")
                        .description(
                                """
                                        Backend cửa hàng thể thao — auth, catalog, coupon, giỏ, đơn COD/VNPay Sandbox, review đã mua và audit quản trị.

                                        **Dùng thử:** gọi POST /api/auth/login, lấy data.token và dán token
                                        (không thêm tiền tố Bearer) vào Authorize. API quản trị yêu cầu role ADMIN;
                                        Swagger không tự cấp quyền. Đọc product/category và các luồng auth công khai không cần JWT.

                                        **Response:** success, message, data, statusCode; lỗi validation có thêm errors theo tên field.
                                        Danh sách product nằm trong data.content, page bắt đầu từ 0, size tối đa 100.
                                        Số tiền dùng số thập phân, không phải chuỗi; tối đa 4 chữ số thập phân.
                                        Ngày giờ LocalDateTime là UTC dạng ISO-8601 không có hậu tố múi giờ.
                                        Upload dùng multipart/form-data: mỗi ảnh là một part images; tối đa 2MB/file,
                                        6MB/request, JPEG/PNG.
                                        Giỏ hàng lấy owner từ JWT, không giữ tồn kho; giá đọc lại từ catalog.
                                        Coupon preview chỉ tham khảo, không tiêu thụ lượt dùng.
                                        Checkout COD dùng VND nguyên đồng, cartVersion và Idempotency-Key, có transaction.
                                        Đơn lưu snapshot; chưa có thanh toán online hoặc trả hàng sau giao.
                                        Review cần đơn COMPLETED/PAID của chính người mua, một review/đơn/sản phẩm.
                                        Review ẩn/xóa không tính điểm; dữ liệu public không lộ userId/orderId.
                                        Order/Review Instant là UTC ISO-8601 có Z; version dùng để tránh ghi đè khi sửa review.
                                        ADMIN hide/unhide review phải có version và lý do, không khôi phục review khách đã xóa.
                                        Các thay đổi account access/product/coupon/order status/moderation ghi audit cùng transaction.
                                        GET /api/admin/audit-events chỉ ADMIN; không có API sửa/xóa lịch sử.
                                        Audit lưu snapshot allowlist dạng chuỗi để đối chiếu, không phải bản sao entity hay lịch sử trước E2.
                                        Các thao tác ghi được audit cần MongoDB replica set/sharded cluster; lỗi audit làm rollback nghiệp vụ.
                                        Dashboard ADMIN chỉ tính doanh thu COD COMPLETED/PAID theo lịch sử hoàn tất,
                                        tách tiền hàng/discount/ship/tổng thu; thống kê ngày UTC [from,to).
                                        Dashboard dùng read-only snapshot transaction; không phải lợi nhuận hoặc đối soát vận chuyển.
                                        """))
                .components(new Components()
                        .addSecuritySchemes(
                                "bearerAuth",
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")
                                        .description(
                                                "Access token từ data.token của /api/auth/login; không dùng refresh token.")));
    }

    @Bean
    public OpenApiCustomizer documentedSchemas() {
        // Add after springdoc clones the base document, avoiding nested map-schema
        // clone limitations.
        return openApi -> {
            openApi.getComponents().addSchemas("ApiError", new ObjectSchema()
                    .addProperty("success", new BooleanSchema().example(false))
                    .addProperty("message", new StringSchema().example("Dữ liệu đầu vào không hợp lệ"))
                    .addProperty("data", new Schema<>().type("null").description("Luôn null khi có lỗi"))
                    .addProperty("statusCode", new IntegerSchema().example(400))
                    .addProperty("errors", new MapSchema().additionalProperties(new StringSchema())
                            .description("Chỉ có khi validation trả lỗi theo field")));
            documentProductMultipart(openApi);
        };
    }

    private void documentProductMultipart(OpenAPI openApi) {
        var product = openApi.getComponents().getSchemas().get("ProductRequest");
        if (product == null)
            return;
        // Bean Validation uses different groups for create/update, but one shared
        // OpenAPI schema cannot.
        var updateRequired = new ArrayList<String>(
                product.getRequired() == null ? java.util.List.of() : product.getRequired());
        updateRequired.remove("images");
        product.setRequired(updateRequired);
        product.addProperty("images", new ArraySchema().maxItems(6)
                .items(new StringSchema().format("binary"))
                .description(
                        "Tùy chọn khi cập nhật; bỏ qua để giữ ảnh cũ, gửi mới để thay toàn bộ. PNG/JPEG, tối đa 2MB/file, 6MB/request."));
        var createRequired = new ArrayList<>(updateRequired);
        createRequired.add("images");
        var create = new ObjectSchema().properties(new LinkedHashMap<>(product.getProperties()))
                .required(createRequired).description("Multipart tạo sản phẩm; bắt buộc 1–6 ảnh.");
        create.addProperty("images", new ArraySchema().minItems(1).maxItems(6)
                .items(new StringSchema().format("binary"))
                .description("Gửi 1–6 part cùng tên images; PNG/JPEG, tối đa 2MB/file, 6MB/request."));
        openApi.getComponents().addSchemas("ProductCreateRequest", create);
        openApi.getPaths().get("/api/products").getPost().getRequestBody().getContent()
                .get(MediaType.MULTIPART_FORM_DATA_VALUE)
                .setSchema(new Schema<>().$ref("#/components/schemas/ProductCreateRequest"));
    }

    /**
     * Keep common errors consistent without adding every ControllerAdvice status to
     * every API.
     */
    @Bean
    public OperationCustomizer documentedErrors() {
        return (operation, handler) -> {
            var responses = operation.getResponses();
            // Controllers document a default 200; explicit 201/202 must not advertise an
            // extra success status.
            boolean explicit200 = java.util.Arrays.stream(handler.getMethod().getAnnotationsByType(
                    io.swagger.v3.oas.annotations.responses.ApiResponse.class)).anyMatch(a -> a.responseCode().equals("200"));
            if (!explicit200 && responses.keySet().stream().anyMatch(code -> code.matches("2\\d{2}") && !code.equals("200"))) {
                responses.remove("200");
            }
            responses.putIfAbsent("500", new ApiResponse().description("Lỗi hệ thống ngoài dự kiến"));
            responses.putIfAbsent("503", new ApiResponse().description("Dịch vụ dữ liệu tạm thời không khả dụng"));
            if (operation.getSecurity() != null && !operation.getSecurity().isEmpty()) {
                responses.putIfAbsent("401",
                        new ApiResponse().description("Thiếu, hết hạn hoặc không hợp lệ access token"));
                responses.putIfAbsent("403", new ApiResponse().description("Không đủ quyền truy cập"));
            }
            for (var parameter : handler.getMethodParameters()) {
                if (parameter.hasParameterAnnotation(Valid.class)
                        || parameter.hasParameterAnnotation(Validated.class)) {
                    responses.putIfAbsent("400",
                            new ApiResponse().description("Validation thất bại hoặc dữ liệu sai định dạng"));
                }
                if (parameter.hasParameterAnnotation(RequestBody.class)
                        || (parameter.hasParameterAnnotation(ModelAttribute.class)
                                && !handler.getMethod().isAnnotationPresent(
                                        org.springframework.web.bind.annotation.GetMapping.class))) {
                    responses.putIfAbsent("415", new ApiResponse().description("Content-Type không được hỗ trợ"));
                }
            }
            // Status annotations describe domain errors; all use the same actual
            // ApiResponse error envelope.
            responses.forEach((code, response) -> {
                if (code.matches("[45]\\d{2}")) {
                    response.setContent(new Content().addMediaType(MediaType.APPLICATION_JSON_VALUE,
                            new io.swagger.v3.oas.models.media.MediaType()
                                    .schema(new Schema<>().$ref("#/components/schemas/ApiError"))));
                    if (code.equals("429"))
                        response.addHeaderObject("Retry-After",
                                new io.swagger.v3.oas.models.headers.Header()
                                        .description("Số giây cần chờ trước khi thử lại")
                                        .schema(new IntegerSchema()));
                    if (code.equals("401"))
                        response.addHeaderObject("WWW-Authenticate",
                                new io.swagger.v3.oas.models.headers.Header()
                                        .schema(new StringSchema().example("Bearer")));
                }
            });
            return operation;
        };
    }
}
