<?php

namespace Tests\Feature;

use App\Models\User;
use App\Services\ProviderVerifier;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\Concerns;
use Tests\TestCase;

class AuthTest extends TestCase
{
    use Concerns, RefreshDatabase;

    private function lastLinkToken(): string
    {
        $messages = app('mailer')->getSymfonyTransport()->messages();
        preg_match('/#token=([A-Za-z0-9]+)/', $messages->last()->getOriginalMessage()->getTextBody(), $m);

        return $m[1];
    }

    private array $device = ['platform' => 'android', 'label' => 'Pixel'];

    public function test_email_register_verify_sign_in_refresh_and_reuse_detection(): void
    {
        $this->postJson('/v1/auth/register', ['email' => 'Sam@Example.test', 'password' => 'long enough pass'])->assertStatus(202);
        // Same answer for an existing email: no disclosure.
        $this->postJson('/v1/auth/register', ['email' => 'sam@example.test', 'password' => 'other long pass'])->assertStatus(202)->assertExactJson(['status' => 'check_email']);
        $this->assertCount(1, app('mailer')->getSymfonyTransport()->messages());

        $this->postJson('/v1/auth/login', ['email' => 'sam@example.test', 'password' => 'long enough pass', 'device' => $this->device])->assertStatus(403);
        $token = $this->lastLinkToken();
        $this->postJson('/v1/auth/verify', ['token' => $token])->assertOk();
        $this->postJson('/v1/auth/verify', ['token' => $token])->assertStatus(410); // one use

        $this->postJson('/v1/auth/login', ['email' => 'sam@example.test', 'password' => 'wrong password!', 'device' => $this->device])->assertStatus(401);
        $login = $this->postJson('/v1/auth/login', ['email' => 'sam@example.test', 'password' => 'long enough pass', 'device' => $this->device])->assertOk()->json();
        $this->assertStringStartsWith('$argon2id$', User::first()->password);

        $rotated = $this->postJson('/v1/auth/refresh', ['refresh_token' => $login['refresh_token']])->assertOk()->json();
        $this->assertNotSame($login['refresh_token'], $rotated['refresh_token']);
        // Reusing a spent refresh token revokes the whole family.
        $this->postJson('/v1/auth/refresh', ['refresh_token' => $login['refresh_token']])->assertStatus(401);
        $this->postJson('/v1/auth/refresh', ['refresh_token' => $rotated['refresh_token']])->assertStatus(401);
        $this->app['auth']->forgetGuards();
        $this->withHeaders(['Authorization' => 'Bearer '.$rotated['access_token']])->getJson('/v1/me')->assertStatus(401);
    }

    public function test_password_reset_is_one_use_and_signs_out_everywhere(): void
    {
        $a = $this->account('pat@example.test');
        $this->postJson('/v1/auth/password/forgot', ['email' => 'nobody@example.test'])->assertStatus(202);
        $this->postJson('/v1/auth/password/forgot', ['email' => 'pat@example.test'])->assertStatus(202);
        $token = $this->lastLinkToken();
        $this->postJson('/v1/auth/password/reset', ['token' => $token, 'password' => 'brand new password'])->assertOk();
        $this->postJson('/v1/auth/password/reset', ['token' => $token, 'password' => 'another new password'])->assertStatus(410);
        $this->as($a)->getJson('/v1/me')->assertStatus(401);
        $this->postJson('/v1/auth/refresh', ['refresh_token' => $a['refresh_token']])->assertStatus(401);
    }

    public function test_provider_sign_in_uses_subject_not_email(): void
    {
        $this->postJson('/v1/auth/provider', ['provider' => 'apple', 'token' => 'x', 'device' => $this->device])->assertStatus(503);

        $this->app->bind(ProviderVerifier::class, fn () => new class implements ProviderVerifier
        {
            public function verify(string $provider, string $token, ?string $nonce): array
            {
                return ['issuer' => 'https://appleid.apple.com', 'subject' => $token, 'email' => 'shared@example.test', 'email_verified' => true];
            }
        });
        $this->account('shared@example.test');
        $first = $this->postJson('/v1/auth/provider', ['provider' => 'apple', 'token' => 'sub-1', 'device' => $this->device])->assertOk()->json();
        $this->assertTrue($first['new_account']);
        $again = $this->postJson('/v1/auth/provider', ['provider' => 'apple', 'token' => 'sub-1', 'device' => ['platform' => 'ios']])->assertOk()->json();
        $this->assertFalse($again['new_account']);
        $this->assertSame($first['account_id'], $again['account_id']);
        // Matching email never merges into the email account.
        $this->assertSame(2, User::count());
    }
}
