package com.thirdparty;

/**
 * Third-party SDK #1 -- DO NOT MODIFY.
 * Amounts are in cents. Returns 0 on success, otherwise an error code:
 *   402 = invalid amount, 451 = amount above the 5,000.00 transaction limit.
 */
public class PayFastClient {
    public int makeTxn(String merchantKey, long amountInCents, String currencyIso) {
        if (amountInCents <= 0) return 402;
        if (amountInCents > 500_000) return 451;
        System.out.println("[PayFast] charged " + amountInCents + " cents " + currencyIso);
        return 0;
    }

    public int reverseTxn(String merchantKey, long amountInCents) {
        if (amountInCents <= 0) return 402;
        System.out.println("[PayFast] refunded " + amountInCents + " cents");
        return 0;
    }
}
