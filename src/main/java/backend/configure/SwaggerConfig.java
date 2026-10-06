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
                                        .addProperty("message",
                                                        new StringSchema().example("Dữ liệu đầu vào không hợp lệ"))
                                        .addProperty("data",
                                                        new Schema<>().type("null").description("Luôn null khi có lỗi"))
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
                                        io.swagger.v3.oas.annotations.responses.ApiResponse.class))
                                        .anyMatch(a -> a.responseCode().equals("200"));
                        if (!explicit200 && responses.keySet().stream()
                                        .anyMatch(code -> code.matches("2\\d{2}") && !code.equals("200"))) {
                                responses.remove("200");
                        }
                        responses.putIfAbsent("500", new ApiResponse().description("Lỗi hệ thống ngoài dự kiến"));
                        responses.putIfAbsent("503",
                                        new ApiResponse().description("Dịch vụ dữ liệu tạm thời không khả dụng"));
                        if (operation.getSecurity() != null && !operation.getSecurity().isEmpty()) {
                                responses.putIfAbsent("401",
                                                new ApiResponse().description(
                                                                "Thiếu, hết hạn hoặc không hợp lệ access token"));
                                responses.putIfAbsent("403", new ApiResponse().description("Không đủ quyền truy cập"));
                        }
                        for (var parameter : handler.getMethodParameters()) {
                                if (parameter.hasParameterAnnotation(Valid.class)
                                                || parameter.hasParameterAnnotation(Validated.class)) {
                                        responses.putIfAbsent("400",
                                                        new ApiResponse().description(
                                                                        "Validation thất bại hoặc dữ liệu sai định dạng"));
                                }
                                if (parameter.hasParameterAnnotation(RequestBody.class)
                                                || (parameter.hasParameterAnnotation(ModelAttribute.class)
                                                                && !handler.getMethod().isAnnotationPresent(
                                                                                org.springframework.web.bind.annotation.GetMapping.class))) {
                                        responses.putIfAbsent("415", new ApiResponse()
                                                        .description("Content-Type không được hỗ trợ"));
                                }
                        }
                        // Status annotations describe domain errors; all use the same actual
                        // ApiResponse error envelope.
                        responses.forEach((code, response) -> {
                                if (code.matches("[45]\\d{2}")) {
                                        response.setContent(new Content().addMediaType(MediaType.APPLICATION_JSON_VALUE,
                                                        new io.swagger.v3.oas.models.media.MediaType()
                                                                        .schema(new Schema<>().$ref(
                                                                                        "#/components/schemas/ApiError"))));
                                        if (code.equals("429"))
                                                response.addHeaderObject("Retry-After",
                                                                new io.swagger.v3.oas.models.headers.Header()
                                                                                .description("Số giây cần chờ trước khi thử lại")
                                                                                .schema(new IntegerSchema()));
                                        if (code.equals("401"))
                                                response.addHeaderObject("WWW-Authenticate",
                                                                new io.swagger.v3.oas.models.headers.Header()
                                                                                .schema(new StringSchema()
                                                                                                .example("Bearer")));
                                }
                        });
                        return operation;
                };
        }
}
