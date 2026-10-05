package backend.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ShippingRecipient(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Pattern(regexp = "(?:0|\\+84)[0-9]{9}", message = "Số điện thoại Việt Nam không hợp lệ") String phone,
        @NotBlank @Size(max = 500) String address) {
    public ShippingRecipient normalized() {
        return new ShippingRecipient(name.trim(), phone.trim(), address.trim());
    }
}
