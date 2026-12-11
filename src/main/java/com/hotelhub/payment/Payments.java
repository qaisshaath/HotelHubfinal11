package com.hotelhub.payment;

import com.hotelhub.domain.Domain.Money;
import com.thirdparty.GlobalPayGateway;
import com.thirdparty.PayFastClient;
import java.math.BigDecimal;
import java.util.*;

/** Adapter boundary keeps third-party SDK types and failures out of the domain. */
public final class Payments {
    private Payments() {}
    public interface PaymentGateway {
        String name();
        String charge(Money amount, String reference) throws PaymentDeclinedException;
        void refund(String transactionReference, Money amount) throws PaymentDeclinedException;
    }
    public static final class PaymentDeclinedException extends Exception {
        public PaymentDeclinedException(String message) { super(message); }
        public PaymentDeclinedException(String message, Throwable cause) { super(message, cause); }
    }
    public static final class PayFastAdapter implements PaymentGateway {
        private final PayFastClient client;
        public PayFastAdapter(PayFastClient client) { this.client = Objects.requireNonNull(client); }
        public String name() { return "PayFast"; }
        public String charge(Money amount, String reference) throws PaymentDeclinedException {
            long cents;
            try { cents = amount.amount().movePointRight(2).longValueExact(); }
            catch (ArithmeticException ex) { throw new PaymentDeclinedException("PayFast rejected an invalid amount", ex); }
            int code = client.makeTxn("HOTELHUB", cents, "USD");
            if (code != 0) throw new PaymentDeclinedException("PayFast declined payment (SDK code " + code + ")");
            return "PF-" + UUID.randomUUID();
        }
        public void refund(String transactionReference, Money amount) throws PaymentDeclinedException {
            int code = client.reverseTxn("HOTELHUB", amount.amount().movePointRight(2).longValueExact());
            if (code != 0) throw new PaymentDeclinedException("PayFast rejected refund (SDK code " + code + ")");
        }
    }
    public static final class GlobalPayAdapter implements PaymentGateway {
        private final GlobalPayGateway gateway;
        public GlobalPayAdapter(GlobalPayGateway gateway) { this.gateway = Objects.requireNonNull(gateway); }
        public String name() { return "GlobalPay"; }
        public String charge(Money amount, String reference) throws PaymentDeclinedException {
            try { return gateway.charge("HOTELHUB", amount.amount(), "USD", reference); }
            catch (GlobalPayGateway.GlobalPayException ex) { throw new PaymentDeclinedException("GlobalPay declined payment: " + ex.getMessage(), ex); }
        }
        public void refund(String transactionReference, Money amount) throws PaymentDeclinedException {
            try { gateway.refund("HOTELHUB", transactionReference, amount.amount()); }
            catch (GlobalPayGateway.GlobalPayException ex) { throw new PaymentDeclinedException("GlobalPay rejected refund: " + ex.getMessage(), ex); }
        }
    }
    public static final class GatewayRegistry {
        private final Map<String, PaymentGateway> gateways;
        public GatewayRegistry(Collection<PaymentGateway> gateways) {
            Map<String, PaymentGateway> map = new LinkedHashMap<>();
            for (PaymentGateway gateway : gateways) map.put(gateway.name().toUpperCase(Locale.ROOT), gateway);
            this.gateways = Map.copyOf(map);
        }
        public PaymentGateway byName(String name) {
            PaymentGateway gateway = gateways.get(name.trim().toUpperCase(Locale.ROOT));
            if (gateway == null) throw new IllegalArgumentException("Unknown payment provider: " + name);
            return gateway;
        }
        public Collection<PaymentGateway> all() { return gateways.values(); }
    }
}
