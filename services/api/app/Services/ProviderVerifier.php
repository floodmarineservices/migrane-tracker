<?php

namespace App\Services;

/**
 * Validates an Apple, Google or Facebook token: signature, issuer, audience, expiry, nonce and replay.
 * Live adapters need the provider client IDs and keys (see docs/SIGN-IN-SETUP.md). Until configured,
 * the API answers provider sign-in with 503 provider_not_configured. Tests bind a fake.
 */
interface ProviderVerifier
{
    /** @return array{issuer:string, subject:string, email:?string, email_verified:bool} */
    public function verify(string $provider, string $token, ?string $nonce): array;
}

