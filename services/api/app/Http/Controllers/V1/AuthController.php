<?php

namespace App\Http\Controllers\V1;

use App\Domain\Totp;
use App\Http\Controllers\Controller;
use App\Models\AuditEvent;
use App\Models\Device;
use App\Models\EmailToken;
use App\Models\Identity;
use App\Models\User;
use App\Services\ProviderVerifier;
use App\Services\TokenService;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Cache;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\Mail;
use Illuminate\Support\Str;

/**
 * Email and provider sign-in. Public answers never reveal whether an email is registered.
 */
class AuthController extends Controller
{
    public function __construct(private TokenService $tokens) {}

    private function deviceRules(): array
    {
        return ['device.platform' => 'required|in:ios,android,watchos,wearos', 'device.label' => 'nullable|string|max:60'];
    }

    private function newDevice(User $user, array $d): Device
    {
        return Device::create(['user_id' => $user->id, 'platform' => $d['platform'], 'label' => $d['label'] ?? null]);
    }

    public function register(Request $r)
    {
        $data = $r->validate(['email' => 'required|email:rfc|max:254', 'password' => 'required|string|min:10|max:200']);
        $email = Str::lower($data['email']);
        if (! User::where('email', $email)->exists()) {
            $user = DB::transaction(function () use ($email, $data) {
                $u = User::create(['email' => $email, 'password' => $data['password']]);
                Identity::create(['user_id' => $u->id, 'provider' => 'email', 'issuer' => 'migrane', 'subject' => $email]);

                return $u;
            });
            $this->sendLink($user, 'verify');
        }

        return response()->json(['status' => 'check_email'], 202);
    }

    public function resend(Request $r)
    {
        $email = Str::lower($r->validate(['email' => 'required|email'])['email']);
        $user = User::where('email', $email)->whereNull('email_verified_at')->first();
        if ($user && Cache::add('resend:'.$user->id, 1, 60)) {
            $this->sendLink($user, 'verify');
        }

        return response()->json(['status' => 'check_email'], 202);
    }

    public function verify(Request $r)
    {
        $row = $this->consume($r->validate(['token' => 'required|string'])['token'], 'verify');
        if (! $row) {
            return response()->json(['error' => 'link_expired_or_used'], 410);
        }
        User::whereKey($row->user_id)->update(['email_verified_at' => now()]);

        return response()->json(['status' => 'verified']);
    }

    public function login(Request $r)
    {
        $data = $r->validate(['email' => 'required|email', 'password' => 'required|string'] + $this->deviceRules());
        $user = User::where('email', Str::lower($data['email']))->first();
        if (! $user || ! $user->password || ! Hash::check($data['password'], $user->password)) {
            return response()->json(['error' => 'invalid_credentials'], 401);
        }
        if (! $user->email_verified_at) {
            return response()->json(['error' => 'email_unverified'], 403);
        }

        return response()->json($this->tokens->issue($user, $this->newDevice($user, $data['device'])));
    }

    public function forgot(Request $r)
    {
        $user = User::where('email', Str::lower($r->validate(['email' => 'required|email'])['email']))->first();
        if ($user && Cache::add('reset:'.$user->id, 1, 60)) {
            $this->sendLink($user, 'reset');
        }

        return response()->json(['status' => 'check_email'], 202);
    }

    public function reset(Request $r)
    {
        $data = $r->validate(['token' => 'required|string', 'password' => 'required|string|min:10|max:200']);
        $row = $this->consume($data['token'], 'reset');
        if (! $row) {
            return response()->json(['error' => 'link_expired_or_used'], 410);
        }
        $user = User::findOrFail($row->user_id);
        $user->update(['password' => $data['password'], 'email_verified_at' => $user->email_verified_at ?? now()]);
        $this->tokens->revokeAll($user);

        return response()->json(['status' => 'password_changed']);
    }

    public function provider(Request $r, ProviderVerifier $verifier)
    {
        $data = $r->validate(['provider' => 'required|in:apple,google,facebook', 'token' => 'required|string|max:8192', 'nonce' => 'nullable|string|max:128'] + $this->deviceRules());
        try {
            $claims = $verifier->verify($data['provider'], $data['token'], $data['nonce'] ?? null);
        } catch (\RuntimeException $e) {
            return $e->getMessage() === 'provider_not_configured'
                ? response()->json(['error' => 'provider_not_configured'], 503)
                : response()->json(['error' => 'provider_token_invalid'], 401);
        }
        // Never merge by matching email: the provider subject is the identity.
        $identity = Identity::where(['provider' => $data['provider'], 'issuer' => $claims['issuer'], 'subject' => $claims['subject']])->first();
        $user = $identity ? User::findOrFail($identity->user_id) : DB::transaction(function () use ($data, $claims) {
            $u = User::create([]);
            Identity::create(['user_id' => $u->id, 'provider' => $data['provider'], 'issuer' => $claims['issuer'], 'subject' => $claims['subject']]);

            return $u;
        });

        return response()->json($this->tokens->issue($user, $this->newDevice($user, $data['device'])) + ['new_account' => ! $identity]);
    }

    public function refresh(Request $r)
    {
        $out = $this->tokens->rotate($r->validate(['refresh_token' => 'required|string'])['refresh_token']);

        return $out ? response()->json($out) : response()->json(['error' => 'reauthenticate'], 401);
    }

    public function logout(Request $r)
    {
        $deviceId = Str::after($r->user()->currentAccessToken()->name, 'device:');
        $this->tokens->revokeDevice(Device::where('user_id', $r->user()->id)->findOrFail($deviceId));

        return response()->noContent();
    }

    public function logoutAll(Request $r)
    {
        $this->tokens->revokeAll($r->user());
        Device::where('user_id', $r->user()->id)->update(['revoked_at' => now()]);

        return response()->noContent();
    }

    /** Admin MFA enrolment: returns the secret once. Needs a session less than 10 minutes old. */
    public function mfaSetup(Request $r)
    {
        $user = $r->user();
        if ($user->mfa_secret) {
            return response()->json(['error' => 'already_enrolled'], 409);
        }
        if ($r->user()->currentAccessToken()->created_at->lt(now()->subMinutes(10))) {
            return response()->json(['error' => 'recent_sign_in_required'], 401);
        }
        $secret = Totp::newSecret();
        $user->forceFill(['mfa_secret' => $secret])->save();
        AuditEvent::record('mfa.enrolled', $user->id, $user->id, null, null);

        return response()->json(['secret' => $secret, 'otpauth' => 'otpauth://totp/Migrane%20Tracker?secret='.$secret.'&issuer=Migrane%20Tracker']);
    }

    public function mfaVerify(Request $r)
    {
        $code = $r->validate(['code' => 'required|digits:6'])['code'];
        $user = $r->user();
        if (! $user->mfa_secret || ! Totp::verify($user->mfa_secret, $code, now()->timestamp)) {
            return response()->json(['error' => 'mfa_invalid'], 401);
        }
        Cache::put('stepup:'.$user->currentAccessToken()->id, true, now()->addMinutes(10));

        return response()->json(['status' => 'step_up_valid', 'expires_in' => 600]);
    }

    private function sendLink(User $user, string $purpose): void
    {
        $token = Str::random(48);
        EmailToken::create([
            'user_id' => $user->id, 'purpose' => $purpose, 'token_hash' => hash('sha256', $token),
            'expires_at' => now()->addMinutes($purpose === 'verify' ? 1440 : 60),
        ]);
        $url = rtrim(config('app.url'), '/').'/'.($purpose === 'verify' ? 'verify-email' : 'reset-password').'#token='.$token;
        $text = $purpose === 'verify'
            ? "Confirm your email for Migrane Tracker:\n\n$url\n\nThis link works once and expires in 24 hours."
            : "Reset your Migrane Tracker password:\n\n$url\n\nThis link works once and expires in 1 hour. If you did not ask for this, ignore this email.";
        Mail::raw($text, fn ($m) => $m->to($user->email)->subject($purpose === 'verify' ? 'Confirm your email' : 'Reset your password'));
    }

    private function consume(string $token, string $purpose): ?EmailToken
    {
        return DB::transaction(function () use ($token, $purpose) {
            $row = EmailToken::where('token_hash', hash('sha256', $token))->where('purpose', $purpose)->lockForUpdate()->first();
            if (! $row || $row->used_at || $row->expires_at->isPast()) {
                return null;
            }
            $row->update(['used_at' => now()]);

            return $row;
        });
    }
}
