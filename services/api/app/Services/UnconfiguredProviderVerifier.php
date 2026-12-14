<?php

namespace App\Services;

class UnconfiguredProviderVerifier implements ProviderVerifier
{
    public function verify(string $provider, string $token, ?string $nonce): array
    {
        throw new \RuntimeException('provider_not_configured');
    }
}
