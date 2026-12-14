<?php

return [
    'store_environment' => env('STORE_ENVIRONMENT', 'production'),
    'products' => [
        'apple' => env('APPLE_PRODUCT_ID', 'com.barryflood.migranetracker.monthly'),
        'google' => env('GOOGLE_PRODUCT_ID', 'migrane_monthly'),
    ],
    // base64 32-byte seed for the Ed25519 access-snapshot key. Keep outside Git.
    'access_signing_seed' => env('ACCESS_SIGNING_SEED'),
];
