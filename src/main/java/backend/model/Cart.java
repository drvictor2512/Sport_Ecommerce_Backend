package backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Cart {

    private List<CartItem> items;

    public void addItem() {
    }

    public void updateItem() {
    }

    public void removeItem() {
    }

    public void clearCart() {
    }

    public BigDecimal calculateTotal() {
        return null;
    }
}