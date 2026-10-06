package backend.dto.payment;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Provider wire contract is NOT the application's ApiResponse envelope. */
public record VnpayIpnResponse(@JsonProperty("RspCode") String rspCode, @JsonProperty("Message") String message) {}
