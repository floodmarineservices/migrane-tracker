<?php

namespace Tests;

use App\Models\Device;
use App\Models\RoleAssignment;
use App\Models\User;
use App\Services\TokenService;
use Illuminate\Support\Str;

trait Concerns
{
    protected function account(string $email = null, string $platform = 'ios'): array
    {
        $user = User::create(['email' => $email ?? Str::random(8).'@example.test', 'password' => 'correct horse battery', 'email_verified_at' => now()]);
        $device = Device::create(['user_id' => $user->id, 'platform' => $platform]);

        return ['user' => $user, 'device' => $device] + app(TokenService::class)->issue($user, $device);
    }

    protected function as(array $acct): static
    {
        $this->app['auth']->forgetGuards();

        return $this->withHeaders(['Authorization' => 'Bearer '.$acct['access_token']]);
    }

    protected function role(array $acct, string $role): void
    {
        RoleAssignment::create(['user_id' => $acct['user']->id, 'role' => $role]);
    }

    protected function stepUp(array $acct): void
    {
        $secret = \App\Domain\Totp::newSecret();
        $acct['user']->forceFill(['mfa_secret' => $secret])->save();
        $this->as($acct)->postJson('/v1/auth/mfa/verify', ['code' => \App\Domain\Totp::code($secret, now()->timestamp)])->assertOk();
    }

    protected function mutation(string $type, array $payload = [], array $extra = []): array
    {
        return array_merge([
            'mutation_id' => (string) Str::uuid(), 'entity_id' => (string) Str::uuid(), 'operation' => 'upsert',
            'base_revision' => null, 'type' => $type, 'occurred_at' => now()->toIso8601ZuluString(), 'payload' => $payload,
        ], $extra);
    }

    protected function push(array $acct, array ...$mutations)
    {
        return $this->as($acct)->postJson('/v1/sync/push', ['device_generation' => 1, 'mutations' => $mutations]);
    }

    protected function fixture(): array
    {
        return json_decode(file_get_contents(__DIR__.'/../../../fixtures/test-month-2026-11.json'), true);
    }
}
