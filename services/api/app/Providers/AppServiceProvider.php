<?php

namespace App\Providers;

use App\Services\ProviderVerifier;
use App\Services\StoreVerifier;
use App\Services\UnconfiguredProviderVerifier;
use App\Services\UnconfiguredStoreVerifier;
use Illuminate\Cache\RateLimiting\Limit;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Support\ServiceProvider;

class AppServiceProvider extends ServiceProvider
{
    public function register(): void
    {
        $this->app->bind(ProviderVerifier::class, UnconfiguredProviderVerifier::class);
        $this->app->bind(StoreVerifier::class, UnconfiguredStoreVerifier::class);
    }

    public function boot(): void
    {
        RateLimiter::for('auth', fn (Request $r) => Limit::perMinute(10)->by($r->ip()));
        RateLimiter::for('admin', fn (Request $r) => Limit::perMinute(60)->by($r->user()?->id ?: $r->ip()));
    }
}
