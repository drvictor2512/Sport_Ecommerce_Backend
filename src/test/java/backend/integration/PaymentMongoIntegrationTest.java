package backend.integration;

import backend.App;
import backend.dto.cart.AddCartItemRequest;
import backend.dto.order.*;
import backend.dto.payment.*;
import backend.exception.*;
import backend.model.*;
import backend.model.Order;
import backend.service.*;
import backend.tools.DataSchema;
import com.mongodb.client.*;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.mongodb.core.*;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfSystemProperty(named="mongo.it.replica",matches="true")
class PaymentMongoIntegrationTest {
    private static final String SECRET="integration-test-vnpay-secret-only";
    private MongoClient client;
    private MongoDatabase db;
    private String name;
    private ConfigurableApplicationContext app;
    private CartService carts;
    private OrderService orders;
    private PaymentService payments;
    private MongoTemplate mongo;
    private VnpayGateway gateway;
    @BeforeAll void start() {
        name="sport_payment_it_"+UUID.randomUUID().toString().replace("-","");
        String uri=System.getProperty("mongo.it.uri");
        if(uri==null || !uri.matches("mongodb://(?:127\\.0\\.0\\.1|localhost):[0-9]+(?:\\?.*)?")) throw new IllegalStateException("Loopback Mongo required");
        client=MongoClients.create(uri);db=client.getDatabase(name);
        new DataSchema(db).apply();
        app=new SpringApplicationBuilder(App.class).run("--server.port=0", "--spring.mongodb.uri="+uri+"/"+name,
                "--app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256", "--app.jwt.expiration-ms=60000",
                "--app.jwt.refresh-expiration-ms=3600000", "--app.cloudinary.cloud-name=test-cloud", "--app.cloudinary.api-key=test-key",
                "--app.cloudinary.api-secret=test-secret", "--app.resend.api-key=test-key", "--app.resend.from-email=test@example.com",
                "--app.vnpay.tmn-code=TEST0001", "--app.vnpay.hash-secret="+SECRET,
                "--app.vnpay.payment-url=https://sandbox.vnpayment.vn/paymentv2/vpcpay.html",
                "--app.vnpay.return-url=http://localhost:8080/api/payments/vnpay/return",
                "--logging.level.root=WARN", "--spring.main.banner-mode=off");
        carts=app.getBean(CartService.class);orders=app.getBean(OrderService.class);payments=app.getBean(PaymentService.class);
        mongo=app.getBean(MongoTemplate.class);gateway=app.getBean(VnpayGateway.class);
    }
    @BeforeEach void reset() {
        for(String collection:List.of("orders","payments","payment_provider_transactions","carts","products","coupons","reviews"))
            db.getCollection(collection).deleteMany(new Document());
        db.getCollection("products").insertOne(new Document("_id","p1").append("name","Sport Product").append("price",new Decimal128(new BigDecimal("100001")))
                .append("version",0L).append("status","ACTIVE").append("stockQuantity",5));
        db.getCollection("coupons").insertOne(new Document("_id","c1").append("code","SALE").append("codeKey","SALE").append("version",0L)
                .append("discountType","FIXED").append("discountValue",new Decimal128(new BigDecimal("10000")))
                .append("minOrderAmount",new Decimal128(BigDecimal.ZERO)).append("startDate",Date.from(Instant.parse("2020-01-01T00:00:00Z")))
                .append("endDate",Date.from(Instant.parse("2099-01-01T00:00:00Z"))).append("usageLimit",1).append("usedCount",0).append("status","ACTIVE"));
    }
    @AfterAll void close() {
        if(app!=null)app.close();
        if(client!=null)try{if(name==null || !name.matches("sport_payment_it_[0-9a-f]{32}"))throw new IllegalStateException("Unsafe DB");db.drop();}finally{client.close();}
    }
    private CheckoutRequest prepare(String user,String coupon) {
        carts.addItem(user,new AddCartItemRequest("p1",1));
        return new CheckoutRequest(carts.getCart(user).cartVersion(),new ShippingRecipient("Buyer","0901234567","123 Test Street"),coupon);
    }
    private VnpayCheckoutDTO checkout(String user,String coupon) {return payments.checkout(user,"intent-1",prepare(user,coupon),"127.0.0.1").checkout();}
    private int stock(){return db.getCollection("products").find().first().getInteger("stockQuantity");}
    private int used(){return db.getCollection("coupons").find().first().getInteger("usedCount");}
    private Payment p(String id){return mongo.findById(id,Payment.class);}
    private Order o(String id){return mongo.findById(id,Order.class);}
    private Map<String,String> fields(VnpayCheckoutDTO result,String response,String status,String txn) {
        Map<String,String> f=new TreeMap<>();f.put("vnp_TmnCode","TEST0001");f.put("vnp_TxnRef",result.payment().id());
        f.put("vnp_Amount",result.payment().amount().multiply(new BigDecimal("100")).toBigIntegerExact().toString());
        f.put("vnp_ResponseCode",response);f.put("vnp_TransactionStatus",status);f.put("vnp_TransactionNo",txn);
        f.put("vnp_BankCode","NCB");f.put("vnp_OrderInfo","Thanh toan don hang "+result.order().id());
        f.put("vnp_PayDate",DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneId.of("Asia/Ho_Chi_Minh")).format(result.order().createdAt()));
        return f;
    }
    private MultiValueMap<String,String> sign(Map<String,String> fields) {
        try {
            String data=new TreeMap<>(fields).entrySet().stream().filter(e->!e.getValue().isEmpty()).map(e->URLEncoder.encode(e.getKey(),StandardCharsets.UTF_8)+"="+URLEncoder.encode(e.getValue(),StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
            Mac mac=Mac.getInstance("HmacSHA512");mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8),"HmacSHA512"));
            var parameters=new LinkedMultiValueMap<String,String>();fields.forEach(parameters::add);
            parameters.add("vnp_SecureHash",HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8))));return parameters;
        }catch(Exception e){throw new AssertionError(e);}
    }
    private String encoded(MultiValueMap<String,String> f){return f.entrySet().stream().flatMap(e->e.getValue().stream().map(v->URLEncoder.encode(e.getKey(),StandardCharsets.UTF_8)+"="+URLEncoder.encode(v,StandardCharsets.UTF_8))).collect(Collectors.joining("&"));}
    @Test void checkoutReservesOnceAndReplayRetainsSamePaymentLink() {
        var request=prepare("alice","SALE");var first=payments.checkout("alice","same-key",request,"127.0.0.1");
        assertThat(first.replayed()).isFalse();assertThat(first.checkout().order().paymentMethod()).isEqualTo("VNPAY");
        assertThat(first.checkout().payment().amount()).isEqualByComparingTo("120001");assertThat(stock()).isEqualTo(4);assertThat(used()).isEqualTo(1);
        var second=payments.checkout("alice","same-key",request,"127.0.0.2");assertThat(second.replayed()).isTrue();
        assertThat(second.checkout().payment().paymentUrl()).isEqualTo(first.checkout().payment().paymentUrl());
        assertThat(stock()).isEqualTo(4);assertThat(db.getCollection("payments").countDocuments()).isEqualTo(1);
        assertThat(carts.getCart("alice").items()).isEmpty();
    }
    @Test void sameKeyDifferentPayloadConflictsWithoutSecondReservation() {
        var request=prepare("alice",null);payments.checkout("alice","same",request,"127.0.0.1");
        var changed=new CheckoutRequest(request.cartVersion(),new ShippingRecipient("Other","0901234567","123 Test Street"),null);
        assertThatThrownBy(()->payments.checkout("alice","same",changed,"127.0.0.1")).isInstanceOf(ResourceConflictException.class);assertThat(stock()).isEqualTo(4);
    }
    @Test void oversizedAmountRollsBackAllPaymentOrderResourcesAndCart() {
        db.getCollection("products").updateOne(new Document("_id","p1"),new Document("$set",new Document("price",new Decimal128(new BigDecimal("10000000000")))));
        var request=prepare("alice","SALE");
        assertThatIllegalArgumentException().isThrownBy(()->payments.checkout("alice","big",request,"127.0.0.1"));
        assertThat(db.getCollection("payments").countDocuments()).isZero();assertThat(db.getCollection("orders").countDocuments()).isZero();
        assertThat(stock()).isEqualTo(5);assertThat(used()).isZero();assertThat(carts.getCart("alice").items()).hasSize(1);
    }
    @Test void successIpnMarksPaidButDoesNotReserveAgainAndDuplicateIs02() {
        var result=checkout("alice","SALE");var callback=sign(fields(result,"00","00","123"));
        assertThat(payments.ipn(callback).rspCode()).isEqualTo("00");assertThat(o(result.order().id()).getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(o(result.order().id()).getStatus()).isEqualTo(OrderStatus.PENDING);assertThat(p(result.payment().id()).getState()).isEqualTo(OnlinePaymentState.SUCCEEDED);
        assertThat(payments.ipn(callback).rspCode()).isEqualTo("02");assertThat(stock()).isEqualTo(4);assertThat(used()).isEqualTo(1);
        assertThat(db.getCollection("payment_provider_transactions").countDocuments()).isEqualTo(1);
    }
    @Test void verifiedFailureCancelsAndRestoresExactlyOnceWithoutRestoringCart() {
        var result=checkout("alice","SALE");var callback=sign(fields(result,"24","02","0"));
        assertThat(payments.ipn(callback).rspCode()).isEqualTo("00");assertThat(payments.ipn(callback).rspCode()).isEqualTo("02");
        assertThat(stock()).isEqualTo(5);assertThat(used()).isZero();assertThat(o(result.order().id()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(p(result.payment().id()).getState()).isEqualTo(OnlinePaymentState.FAILED);assertThat(carts.getCart("alice").items()).isEmpty();
    }
    @Test void signedBrowserReturnNeverWritesEvenWithSuccessOrFailure() {
        var result=checkout("alice","SALE");var before=p(result.payment().id()).getVersion();
        payments.browserReturn(sign(fields(result,"00","00","123")));payments.browserReturn(sign(fields(result,"24","02","0")));
        assertThat(p(result.payment().id()).getVersion()).isEqualTo(before);assertThat(o(result.order().id()).getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        assertThat(stock()).isEqualTo(4);assertThat(used()).isEqualTo(1);assertThat(db.getCollection("payment_provider_transactions").countDocuments()).isZero();
    }
    @Test void tamperedIpnRejectedWithoutAnyStateChange() {
        var result=checkout("alice",null);var callback=sign(fields(result,"00","00","123"));callback.set("vnp_Amount","1");
        assertThat(payments.ipn(callback).rspCode()).isEqualTo("97");assertThat(p(result.payment().id()).getState()).isEqualTo(OnlinePaymentState.PENDING);assertThat(stock()).isEqualTo(4);
    }
    @Test void signedWrongAmountRejectedWithoutLedgerOrOrderUpdate() {
        var result=checkout("alice",null);var f=fields(result,"00","00","123");f.put("vnp_Amount","1");
        assertThat(payments.ipn(sign(f)).rspCode()).isEqualTo("04");assertThat(o(result.order().id()).getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        assertThat(db.getCollection("payment_provider_transactions").countDocuments()).isZero();
    }
    @Test void signedUnknownReferenceIs01() {
        var result=checkout("alice",null);var f=fields(result,"00","00","123");f.put("vnp_TxnRef","VP"+"f".repeat(64));assertThat(payments.ipn(sign(f)).rspCode()).isEqualTo("01");
    }
    @ParameterizedTest @ValueSource(strings={"01","04","05","06","07","09","99"})
    void uncertainOrDebitedStatesNeverReleaseInventory(String status) {
        var result=checkout("alice","SALE");assertThat(payments.ipn(sign(fields(result,"07",status,"123"))).rspCode()).isEqualTo("00");
        assertThat(p(result.payment().id()).getState()).isEqualTo(OnlinePaymentState.REQUIRES_RECONCILIATION);
        assertThat(stock()).isEqualTo(4);assertThat(used()).isEqualTo(1);assertThat(o(result.order().id()).getStatus()).isEqualTo(OrderStatus.PENDING);
    }
    @Test void localExpiryAndClosedBrowserKeepResourcesPending() {
        var result=checkout("alice","SALE");PaymentService future=service(app.getBean(OrderTransactions.class),gateway,Clock.offset(Clock.systemUTC(),Duration.ofMinutes(30)));
        var status=future.get("alice",result.payment().id(),false);assertThat(status.linkExpired()).isTrue();assertThat(status.paymentUrl()).isNull();
        assertThat(status.state()).isEqualTo(OnlinePaymentState.PENDING);assertThat(stock()).isEqualTo(4);assertThat(used()).isEqualTo(1);
    }
    @Test void successReceivedAfterLocalExpiryStillMarksPaid() {
        var result=checkout("alice",null);PaymentService future=service(app.getBean(OrderTransactions.class),gateway,Clock.offset(Clock.systemUTC(),Duration.ofMinutes(30)));
        assertThat(future.ipn(sign(fields(result,"00","00","123"))).rspCode()).isEqualTo("00");assertThat(o(result.order().id()).getPaymentStatus()).isEqualTo(PaymentStatus.PAID);assertThat(stock()).isEqualTo(4);
    }
    @Test void lateSuccessAfterReleasedFailureRequiresRefundNeverResurrectsOrder() {
        var result=checkout("alice","SALE");payments.ipn(sign(fields(result,"24","02","0")));
        var success=sign(fields(result,"00","00","123"));assertThat(payments.ipn(success).rspCode()).isEqualTo("00");
        assertThat(p(result.payment().id()).getState()).isEqualTo(OnlinePaymentState.REFUND_REQUIRED);assertThat(o(result.order().id()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(stock()).isEqualTo(5);assertThat(used()).isZero();assertThat(payments.ipn(success).rspCode()).isEqualTo("02");
    }
    @Test void failureAfterSuccessCannotDowngradePaidOrder() {
        var result=checkout("alice","SALE");payments.ipn(sign(fields(result,"00","00","123")));
        assertThat(payments.ipn(sign(fields(result,"24","02","0"))).rspCode()).isEqualTo("02");assertThat(o(result.order().id()).getPaymentStatus()).isEqualTo(PaymentStatus.PAID);assertThat(stock()).isEqualTo(4);
    }
    @Test void providerTransactionCannotPayTwoOrdersEvenWithNumericAliases() {
        var first=checkout("alice",null);var second=checkout("bob",null);
        payments.ipn(sign(fields(first,"00","00","123")));
        assertThat(payments.ipn(sign(fields(second,"00","00","00123"))).rspCode()).isEqualTo("99");
        assertThat(o(second.order().id()).getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);assertThat(db.getCollection("payment_provider_transactions").countDocuments()).isEqualTo(1);
    }
    @Test void adminCannotShipUnpaidOrCancelPaidOnlineAndCompletingDoesNotFakePayment() {
        var result=checkout("alice",null);String id=result.order().id();
        assertThatThrownBy(()->orders.changeStatus("admin",id,OrderStatus.CONFIRMED,true)).isInstanceOf(ResourceConflictException.class);
        assertThatThrownBy(()->orders.cancel("alice",id,false)).isInstanceOf(ResourceConflictException.class);
        payments.ipn(sign(fields(result,"00","00","123")));
        assertThatThrownBy(()->orders.cancel("admin",id,true)).isInstanceOf(ResourceConflictException.class);
        orders.changeStatus("admin",id,OrderStatus.CONFIRMED,true);orders.changeStatus("admin",id,OrderStatus.SHIPPING,true);
        assertThat(orders.changeStatus("admin",id,OrderStatus.COMPLETED,true).paymentStatus()).isEqualTo(PaymentStatus.PAID);
    }
    @Test void adminCannotCancelPaidOnlineOrderAtAnyStageAndStockStaysSold() {
        var result=checkout("alice","SALE");String id=result.order().id();
        payments.ipn(sign(fields(result,"00","00","123")));
        assertThatThrownBy(()->orders.cancel("admin",id,true)).isInstanceOf(ResourceConflictException.class);
        orders.changeStatus("admin",id,OrderStatus.CONFIRMED,true);
        assertThatThrownBy(()->orders.cancel("admin",id,true)).isInstanceOf(ResourceConflictException.class);
        assertThat(o(id).getStatus()).isEqualTo(OrderStatus.CONFIRMED);assertThat(o(id).getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(p(result.payment().id()).getState()).isEqualTo(OnlinePaymentState.SUCCEEDED);assertThat(stock()).isEqualTo(4);assertThat(used()).isEqualTo(1);
    }
    @Test void adminCancelOfUnpaidOnlineOrderClosesPaymentSoLateCallbacksAreHandled() {
        var result=checkout("alice","SALE");String id=result.order().id(),paymentId=result.payment().id();
        orders.cancel("admin",id,true);
        assertThat(p(paymentId).getState()).isEqualTo(OnlinePaymentState.FAILED);assertThat(o(id).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(stock()).isEqualTo(5);assertThat(used()).isZero();
        assertThat(payments.ipn(sign(fields(result,"24","02","0"))).rspCode()).isEqualTo("02");
        assertThat(payments.ipn(sign(fields(result,"00","00","123"))).rspCode()).isEqualTo("00");
        assertThat(p(paymentId).getState()).isEqualTo(OnlinePaymentState.REFUND_REQUIRED);assertThat(o(id).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(stock()).isEqualTo(5);
    }
    @Test void adminCancelOfReconciliationOrderClosesPayment() {
        var result=checkout("alice",null);
        payments.ipn(sign(fields(result,"07","00","123")));
        assertThat(p(result.payment().id()).getState()).isEqualTo(OnlinePaymentState.REQUIRES_RECONCILIATION);
        orders.cancel("admin",result.order().id(),true);
        assertThat(p(result.payment().id()).getState()).isEqualTo(OnlinePaymentState.FAILED);assertThat(stock()).isEqualTo(5);
    }
    @Test void customerCancelWaitsForGraceThenClosesPayment() {
        var result=checkout("alice","SALE");String id=result.order().id();
        assertThatThrownBy(()->ordersAt(Duration.ofMinutes(15)).cancel("alice",id,false))
                .isInstanceOf(ResourceConflictException.class).hasMessageContaining("phút");
        assertThat(o(id).getStatus()).isEqualTo(OrderStatus.PENDING);assertThat(stock()).isEqualTo(4);
        ordersAt(Duration.ofMinutes(21)).cancel("alice",id,false);
        assertThat(o(id).getStatus()).isEqualTo(OrderStatus.CANCELLED);assertThat(p(result.payment().id()).getState()).isEqualTo(OnlinePaymentState.FAILED);
        assertThat(stock()).isEqualTo(5);assertThat(used()).isZero();
    }
    @Test void expiryJobWaitsForGraceSoLastSecondPaymentStillMarksPaid() {
        var result=checkout("alice",null);String paymentId=result.payment().id();
        var withinGrace=service(app.getBean(OrderTransactions.class),gateway,Clock.offset(Clock.systemUTC(),Duration.ofMinutes(15)));
        assertThat(withinGrace.expirePending(paymentId)).isFalse();assertThat(stock()).isEqualTo(4);
        assertThat(withinGrace.ipn(sign(fields(result,"00","00","123"))).rspCode()).isEqualTo("00");
        assertThat(p(paymentId).getState()).isEqualTo(OnlinePaymentState.SUCCEEDED);
        assertThat(o(result.order().id()).getPaymentStatus()).isEqualTo(PaymentStatus.PAID);assertThat(stock()).isEqualTo(4);
    }
    @Test void expiryJobClosesStalePaymentOfOrderCancelledByOlderCodeWithoutReleasingTwice() {
        var result=checkout("alice",null);String paymentId=result.payment().id();
        // Older code cancelled the order (and released stock) but left its payment PENDING.
        db.getCollection("orders").updateOne(new Document("_id",result.order().id()),
                new Document("$set",new Document("status","CANCELLED").append("paymentStatus","CANCELLED")));
        var afterGrace=service(app.getBean(OrderTransactions.class),gateway,Clock.offset(Clock.systemUTC(),Duration.ofMinutes(30)));
        assertThat(afterGrace.expirePending(paymentId)).isTrue();
        assertThat(p(paymentId).getState()).isEqualTo(OnlinePaymentState.FAILED);assertThat(stock()).isEqualTo(4);
        assertThat(afterGrace.expirePending(paymentId)).isFalse();
    }
    private OrderService ordersAt(Duration offset) {
        return new OrderService(mongo,app.getBean(OrderTransactions.class),app.getBean(CouponService.class),Clock.offset(Clock.systemUTC(),offset),
                app.getBean(jakarta.validation.Validator.class),new BigDecimal("30000"),app.getBean(backend.configure.VnpayProperties.class));
    }
    @Test void paymentLookupEnforcesOwnerAndOmitsMerchantRawCallbackAndProviderTransaction() {
        var result=checkout("alice",null);
        assertThatThrownBy(()->payments.get("bob",result.payment().id(),false)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(payments.get("admin",result.payment().id(),true).id()).isEqualTo(result.payment().id());
        assertThat(orders.get("alice",result.order().id(),false).paymentMethod()).isEqualTo("VNPAY");
    }
    private PaymentService service(OrderTransactions tx,VnpayGateway gw,Clock clock) {return new PaymentService(mongo,tx,orders,gw,clock);}
    private OrderTransactions failingPaymentWrite() {
        return new OrderTransactions(mongo){@Override public <T>T execute(Function<MongoOperations,T> work){return super.execute(ops->{
            MongoOperations failing=spy(ops);
            doThrow(new DataIntegrityViolationException("fault after order/resources writes")).when(failing).updateFirst(any(Query.class),any(Update.class),eq(Payment.class));
            return work.apply(failing);
        });}};
    }
    @Test void failureDuringPaymentSaveRollsBackPaidOrderAndTransactionBinding() {
        var result=checkout("alice",null);var broken=service(failingPaymentWrite(),gateway,Clock.systemUTC());
        assertThat(broken.ipn(sign(fields(result,"00","00","123"))).rspCode()).isEqualTo("99");
        assertThat(o(result.order().id()).getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);assertThat(p(result.payment().id()).getState()).isEqualTo(OnlinePaymentState.PENDING);
        assertThat(db.getCollection("payment_provider_transactions").countDocuments()).isZero();
    }
    @Test void failureDuringPaymentSaveRollsBackCancelledOrderStockAndCouponRelease() {
        var result=checkout("alice","SALE");var broken=service(failingPaymentWrite(),gateway,Clock.systemUTC());
        assertThat(broken.ipn(sign(fields(result,"24","02","0"))).rspCode()).isEqualTo("99");
        assertThat(o(result.order().id()).getStatus()).isEqualTo(OrderStatus.PENDING);assertThat(stock()).isEqualTo(4);assertThat(used()).isEqualTo(1);
    }
    @Test void simultaneousIdenticalCheckoutAndIpnAreIdempotent() throws Exception {
        var request=prepare("alice",null);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var latch=new CountDownLatch(1);var a=pool.submit(()->{latch.await();return payments.checkout("alice","race",request,"127.0.0.1");});
            var b=pool.submit(()->{latch.await();return payments.checkout("alice","race",request,"127.0.0.1");});latch.countDown();
            var result=a.get(20,TimeUnit.SECONDS).checkout();assertThat(b.get(20,TimeUnit.SECONDS).checkout().payment().id()).isEqualTo(result.payment().id());
            var callback=sign(fields(result,"00","00","123"));var ipnLatch=new CountDownLatch(1);
            var c=pool.submit(()->{ipnLatch.await();return payments.ipn(callback).rspCode();});var d=pool.submit(()->{ipnLatch.await();return payments.ipn(callback).rspCode();});ipnLatch.countDown();
            assertThat(List.of(c.get(20,TimeUnit.SECONDS),d.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder("00","02");
        }
        assertThat(stock()).isEqualTo(4);assertThat(db.getCollection("payments").countDocuments()).isEqualTo(1);
    }
    @Test void missingOrInvalidProviderPayDateDoesNotPayOrCreateLedger() {
        var result=checkout("alice",null);var f=fields(result,"00","00","123");f.remove("vnp_PayDate");
        assertThat(payments.ipn(sign(f)).rspCode()).isEqualTo("99");
        f.put("vnp_PayDate","20260230080000");assertThat(payments.ipn(sign(f)).rspCode()).isEqualTo("99");
        assertThat(o(result.order().id()).getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);assertThat(db.getCollection("payment_provider_transactions").countDocuments()).isZero();
    }
    @Test void signedMerchantCurrencyAndParameterDuplicationRejectedBeforeDbWrites() {
        var result=checkout("alice",null);var f=fields(result,"00","00","123");f.put("vnp_TmnCode","OTHER001");
        assertThat(payments.ipn(sign(f)).rspCode()).isEqualTo("97");f.put("vnp_TmnCode","TEST0001");f.put("vnp_CurrCode","USD");
        assertThat(payments.ipn(sign(f)).rspCode()).isEqualTo("97");f.remove("vnp_CurrCode");var dup=sign(f);dup.add("vnp_Amount",f.get("vnp_Amount"));
        assertThat(payments.ipn(dup).rspCode()).isEqualTo("97");assertThat(p(result.payment().id()).getVersion()).isZero();
    }
    @Test void corruptedOrderAmountCannotBePaidEvenWithValidCallback() {
        var result=checkout("alice",null);db.getCollection("orders").updateOne(new Document("_id",result.order().id()),new Document("$set",new Document("grandTotal",new Decimal128(BigDecimal.ONE))));
        assertThat(payments.ipn(sign(fields(result,"00","00","123"))).rspCode()).isEqualTo("99");assertThat(o(result.order().id()).getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
    }
    @Test void repeatedUnknownCallbackIsNoOpAndThenSuccessCanResolveIt() {
        var result=checkout("alice","SALE");var unknown=sign(fields(result,"07","07","123"));payments.ipn(unknown);
        Long version=p(result.payment().id()).getVersion();assertThat(payments.ipn(unknown).rspCode()).isEqualTo("02");assertThat(p(result.payment().id()).getVersion()).isEqualTo(version);
        assertThat(payments.ipn(sign(fields(result,"00","00","123"))).rspCode()).isEqualTo("00");assertThat(stock()).isEqualTo(4);assertThat(used()).isEqualTo(1);
    }
    @Test void completedOnlineOrderCanBeReviewedUsingPurchasedSnapshot() {
        var result=checkout("alice",null);payments.ipn(sign(fields(result,"00","00","123")));String id=result.order().id();
        orders.changeStatus("admin",id,OrderStatus.CONFIRMED,true);orders.changeStatus("admin",id,OrderStatus.SHIPPING,true);orders.changeStatus("admin",id,OrderStatus.COMPLETED,true);
        var review=app.getBean(ReviewService.class).create("alice",id,"p1",new backend.dto.review.CreateReviewRequest(5,"Good product"));assertThat(review.orderId()).isEqualTo(id);
    }
    @Test void realHttpAnonymousIpnUsesProviderContractAndReturnDoesNotMutate() throws Exception {
        var result=checkout("alice",null);var callback=sign(fields(result,"00","00","123"));
        String base="http://127.0.0.1:"+app.getEnvironment().getProperty("local.server.port");var http=HttpClient.newHttpClient();
        var browser=http.send(HttpRequest.newBuilder(URI.create(base+"/api/payments/vnpay/return?"+encoded(callback))).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(browser.statusCode()).isEqualTo(200);assertThat(o(result.order().id()).getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        var ipn=http.send(HttpRequest.newBuilder(URI.create(base+"/api/payments/vnpay/ipn?"+encoded(callback))).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(ipn.statusCode()).isEqualTo(200);assertThat(ipn.body()).contains("\"RspCode\":\"00\"").doesNotContain("statusCode","recipient","userId");
        var protectedRoute=http.send(HttpRequest.newBuilder(URI.create(base+"/api/payments/"+result.payment().id())).GET().build(),HttpResponse.BodyHandlers.ofString());assertThat(protectedRoute.statusCode()).isEqualTo(401);
    }
}
