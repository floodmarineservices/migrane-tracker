<?php

namespace App\Services;

class UnconfiguredStoreVerifier implements StoreVerifier
{
    public function verify(string $store, string $proof): array
    {
        throw new \RuntimeException('store_verification_not_configured');
    }
}
