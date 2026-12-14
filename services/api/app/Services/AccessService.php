<?php

namespace App\Services;

use App\Domain\AccessPolicy;
use App\Models\FreeWindow;
use App\Models\Grant;
use App\Models\StoreSubscription;
use App\Models\User;
use Carbon\CarbonImmutable;

/** Collects the account's access inputs and returns a decision with a signed offline snapshot. */
class AccessService
{
    public const SNAPSHOT_HOURS = 24;

    public function storeState(User $user, CarbonImmutable $now): array
    {
        $subs = StoreSubscription::where('user_id', $user->id)->where('environment', config('migrane.store_environment'))->get();
        // Any verified paid source wins; check every source before removing benefits.
        foreach ($subs as $s) {
            if (in_array($s->state, AccessPolicy::PAID_STATES, true) && ($s->paid_through === null || $now->lt($s->paid_through) || $s->state === 'grace')) {
                return [$s->state, $s];
            }
        }

        return [$subs->sortByDesc('updated_at')->first()?->state ?? 'none', $subs->first()];
    }

    public function grantScopes(User $user, CarbonImmutable $now): array
    {
        return Grant::where('beneficiary_id', $user->id)->whereNull('revoked_at')->get()
            ->filter(fn (Grant $g) => $g->validAt($now))
            ->flatMap(fn (Grant $g) => $g->scopes())->unique()->values()->all();
    }

    public function decide(User $user, ?CarbonImmutable $now = null): array
    {
        $now ??= CarbonImmutable::now();
        $first = FreeWindow::find($user->id)?->first_save_at;
        [$state, $sub] = $this->storeState($user, $now);
        $scopes = $this->grantScopes($user, $now);
        $decision = AccessPolicy::decide($now, $first, $state, $scopes, $user->hasRole('owner', 'manager'));

        $body = [
            'account_id' => $user->id,
            'server_time' => $now->toIso8601ZuluString(),
            'free_start' => $first?->toIso8601ZuluString(),
            'free_until' => $decision['free_until'],
            'store_state' => $state,
            'paid_through' => $sub?->paid_through?->toIso8601ZuluString(),
            'complimentary_scopes' => $scopes,
            'benefits' => array_diff_key($decision, ['free_until' => 1, 'source' => 1]),
            'source' => $decision['source'],
            'next_recheck' => $now->addHours(6)->toIso8601ZuluString(),
            'snapshot_expires' => $now->addHours(self::SNAPSHOT_HOURS)->toIso8601ZuluString(),
        ];

        return $body + ['snapshot' => $this->sign($body)];
    }

    /** Ed25519 signature over the canonical JSON body. Phones verify with the published public key. */
    public function sign(array $body): array
    {
        $json = json_encode($body, JSON_UNESCAPED_SLASHES);
        $kp = $this->keypair();

        return [
            'payload' => base64_encode($json),
            'signature' => base64_encode(sodium_crypto_sign_detached($json, sodium_crypto_sign_secretkey($kp))),
            'key_id' => substr(hash('sha256', sodium_crypto_sign_publickey($kp)), 0, 16),
        ];
    }

    public function publicKey(): string
    {
        return base64_encode(sodium_crypto_sign_publickey($this->keypair()));
    }

    private function keypair(): string
    {
        $seed = config('migrane.access_signing_seed');
        $seed = $seed ? base64_decode($seed) : hash('sha256', 'access-snapshot|'.config('app.key'), true);

        return sodium_crypto_sign_seed_keypair($seed);
    }
}
