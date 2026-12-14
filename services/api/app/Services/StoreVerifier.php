<?php

namespace App\Services;

/**
 * Verifies store proof server-side (StoreKit 2 signed transactions, Play purchases.subscriptionsv2.get).
 * Never accepts a client "paid" flag. Live adapters need App Store Connect and Play Console credentials;
 * until those exist the container binds UnconfiguredStoreVerifier, and tests bind a fake.
 */
interface StoreVerifier
{
    /**
     * @return array{store:string, environment:string, product_id:string, original_transaction_id:string,
     *               app_account_token:?string, state:string, paid_through:?string}
     */
    public function verify(string $store, string $proof): array;
}

