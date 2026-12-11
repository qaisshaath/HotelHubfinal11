package com.hotelhub.pricing;

import com.hotelhub.domain.Domain.*;
import java.math.BigDecimal;
import java.util.Objects;

/** Strategy and Decorator implementations. Subtotals remain unrounded until the final policy result. */
public final class Pricing {
    private Pricing() {}
    public interface PriceCalculator { BigDecimal subtotal(); }
    public static final class RoomPrice implements PriceCalculator {
        private final Room room; private final long nights;
        public RoomPrice(Room room, long nights) { this.room = Objects.requireNonNull(room); if (nights <= 0) throw new IllegalArgumentException("Nights must be positive"); this.nights = nights; }
        public BigDecimal subtotal() { return room.nightlyCharge().multiply(BigDecimal.valueOf(nights)).add(room.oneTimeCharge()); }
    }
    public abstract static class ExtraDecorator implements PriceCalculator {
        protected final PriceCalculator inner;
        protected ExtraDecorator(PriceCalculator inner) { this.inner = Objects.requireNonNull(inner); }
    }
    public static final class ExtraBedDecorator extends ExtraDecorator {
        private final long nights;
        public ExtraBedDecorator(PriceCalculator inner, long nights) { super(inner); this.nights = nights; }
        public BigDecimal subtotal() { return inner.subtotal().add(new BigDecimal("15.00").multiply(BigDecimal.valueOf(nights))); }
    }
    public static final class AirportPickupDecorator extends ExtraDecorator {
        public AirportPickupDecorator(PriceCalculator inner) { super(inner); }
        public BigDecimal subtotal() { return inner.subtotal().add(new BigDecimal("20.00")); }
    }
    public static final class LateCheckoutDecorator extends ExtraDecorator {
        public LateCheckoutDecorator(PriceCalculator inner) { super(inner); }
        public BigDecimal subtotal() { return inner.subtotal().add(new BigDecimal("25.00")); }
    }

    public interface PricingStrategy { Money total(BigDecimal subtotal, Guest guest, DateRange dates); String name(); }
    public static final class StandardPricing implements PricingStrategy {
        public String name() { return "Standard"; }
        public Money total(BigDecimal subtotal, Guest guest, DateRange dates) {
            BigDecimal amount = subtotal;
            int month = dates.checkIn().getMonthValue();
            if (month == 7 || month == 8) amount = amount.multiply(new BigDecimal("1.20"));
            if (dates.nights() >= 7) amount = amount.multiply(new BigDecimal("0.90"));
            amount = amount.multiply(guest.membership().discountFactor());
            amount = amount.multiply(new BigDecimal("1.16"));
            return Money.of(amount);
        }
    }
    public static final class RamadanPricing implements PricingStrategy {
        public String name() { return "Ramadan Offer"; }
        public Money total(BigDecimal subtotal, Guest guest, DateRange dates) {
            return Money.of(subtotal.multiply(new BigDecimal("0.85")).multiply(new BigDecimal("1.16")));
        }
    }

    public interface RefundStrategy { Money refund(Money paid, Guest guest, long daysBeforeCheckIn); }
    public static final class StandardRefundStrategy implements RefundStrategy {
        public Money refund(Money paid, Guest guest, long days) {
            if (guest.membership().hasGuaranteedFullRefund() || days >= 7) return paid;
            if (days >= 2) return Money.of(paid.amount().multiply(new BigDecimal("0.50")));
            return Money.of("0.00");
        }
    }
}
