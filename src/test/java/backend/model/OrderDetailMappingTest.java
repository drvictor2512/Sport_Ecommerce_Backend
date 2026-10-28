package backend.model;

import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class OrderDetailMappingTest {
    private MappingMongoConverter converter;

    @BeforeEach
    void setUp() {
        var conversions = MongoCustomConversions.create(adapter -> {});
        var context = new MongoMappingContext();
        context.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        converter = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, context);
        converter.setCustomConversions(conversions);
        converter.afterPropertiesSet();
    }

    @Test
    void readsExistingEmbeddedItemsAsOrderDetailWithoutChangingStoredFields() {
        Document stored = new Document("_id", "cod_test").append("schemaVersion", 1)
                .append("items", List.of(new Document("productId", "p1").append("productName", "Shoe")
                        .append("imageUrl", "https://example.com/shoe.jpg").append("quantity", 2)
                        .append("unitPrice", new Decimal128(new BigDecimal("100000")))
                        .append("subtotal", new Decimal128(new BigDecimal("200000")))));

        Order order = converter.read(Order.class, stored);
        OrderDetail detail = order.getItems().getFirst();
        assertEquals("p1", detail.productId());
        assertEquals("Shoe", detail.productName());
        assertEquals(2, detail.quantity());
        assertEquals(new BigDecimal("100000"), detail.unitPrice());
        assertEquals(new BigDecimal("200000"), detail.subtotal());
    }

    @Test
    void writesEmbeddedDetailAndPreservesJsonContract() {
        var detail = new OrderDetail("p1", "Shoe", "https://example.com/shoe.jpg", 2,
                new BigDecimal("100000"), new BigDecimal("200000"));
        Order order = Order.builder().id("cod_test").items(List.of(detail)).build();
        Document stored = new Document();
        converter.write(order, stored);
        Document item = stored.getList("items", Document.class).getFirst();
        assertEquals(Set.of("productId", "productName", "imageUrl", "quantity", "unitPrice", "subtotal"), item.keySet());
        assertInstanceOf(Decimal128.class, item.get("unitPrice"));
        assertInstanceOf(Decimal128.class, item.get("subtotal"));
        assertEquals(detail, converter.read(Order.class, stored).getItems().getFirst());

        var json = JsonMapper.builder().build().readTree(JsonMapper.builder().build().writeValueAsString(detail));
        assertEquals("p1", json.get("productId").asString());
        assertEquals(2, json.get("quantity").asInt());
        assertFalse(json.has("id"));
        assertFalse(json.has("orderId"));
    }
}
