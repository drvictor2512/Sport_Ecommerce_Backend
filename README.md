# ApexSport Backend

REST API for the ApexSport sports equipment e-commerce platform. It powers the storefront, customer accounts, checkout, and administration tools.

## Tech Stack

- Java 21, Spring Boot 4, and Maven
- MongoDB with Spring Data MongoDB
- Spring Security and JWT authentication
- Cloudinary for images and Resend for email
- VNPay Sandbox for online payments
- Spring AI and Google Gemini for product chat
- Swagger UI / OpenAPI for API documentation

## Features

- Registration, email OTP verification, login, and password recovery
- Product catalog, categories, shopping cart, and coupons
- Cash on delivery and VNPay Sandbox checkout
- Order tracking and verified purchase reviews
- Admin dashboard, catalog management, review moderation, and account access controls
- AI product assistance with MongoDB vector retrieval

## Getting Started

Run the following commands from this directory. You need JDK 21 and a MongoDB deployment that supports transactions, such as MongoDB Atlas or a local replica set.

### 1. Configure the environment

Copy `.env.example` to `.env`:

```powershell
Copy-Item .env.example .env
```

Update these settings before starting:

| Variable | Purpose |
| --- | --- |
| `MONGODB_URI` | MongoDB connection string, including the database name |
| `JWT_SECRET` | Random signing secret of at least 32 bytes |
| `ALLOWED_ORIGINS` | Allowed frontend origins, e.g. `http://localhost:5173` |
| `CLOUD_NAME`, `CLOUD_API_KEY`, `CLOUD_API_SECRET` | Cloudinary credentials for image uploads |
| `RESEND_API_KEY`, `RESEND_DOMAIN` | Resend credentials and verified sender for email OTP flows |

Keep the remaining defaults unless your environment requires changes. See [.env.example](.env.example) for the complete configuration.

### 2. Prepare the database

The API checks required data rules and indexes at startup. Build the application and audit the database first:

```powershell
.\mvnw.cmd package -DskipTests
java "-Dloader.main=backend.tools.SchemaTool" -cp target/Nhom7_Backend-0.0.1-SNAPSHOT.jar org.springframework.boot.loader.launch.PropertiesLauncher audit
```

For a new database, or after reviewing the audit, apply the schema:

```powershell
java "-Dloader.main=backend.tools.SchemaTool" -cp target/Nhom7_Backend-0.0.1-SNAPSHOT.jar org.springframework.boot.loader.launch.PropertiesLauncher apply --confirm
```

Stop the API and other database writers before applying changes. Back up an existing database first.

### 3. Start the API

```powershell
.\mvnw.cmd spring-boot:run
```

- API base URL: <http://localhost:8080/api>
- Swagger UI: <http://localhost:8080/swagger-ui/index.html>
- OpenAPI specification: <http://localhost:8080/v3/api-docs>

On macOS or Linux, use `./mvnw` instead of `.\mvnw.cmd`.

## Optional Integrations

- **VNPay:** Configure `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET`, `VNPAY_PAYMENT_URL`, and `VNPAY_RETURN_URL`. The local return URL is `http://localhost:5173/payments/vnpay/return`. The IPN endpoint is `/api/payments/vnpay/ipn` and must be reachable by VNPay. Without payment credentials, cash on delivery remains available.
- **AI chat:** Set `GEMINI_API_KEY`. Product retrieval also requires product embeddings and the MongoDB vector index named by `PRODUCT_VECTOR_INDEX`; these are not created at API startup. Leave the key blank to disable AI without blocking startup.

## Development Commands

| Command | Description |
| --- | --- |
| `.\mvnw.cmd test` | Run tests |
| `.\mvnw.cmd package` | Run tests and build the application JAR |
| `java -jar target/Nhom7_Backend-0.0.1-SNAPSHOT.jar` | Run the packaged application |

## Project Structure

```text
src/main/java/backend/
  configure/    Application and security configuration
  controller/   REST endpoints
  dto/          Request and response models
  model/        MongoDB document models
  repository/   Data access
  service/      Business logic and integrations
  tools/        Database schema utilities
src/main/resources/   Application settings
src/test/             Automated tests
```

Frontend setup: [ApexSport Frontend](../SportEquipment_Ecommerce_Frontend/README.md).
